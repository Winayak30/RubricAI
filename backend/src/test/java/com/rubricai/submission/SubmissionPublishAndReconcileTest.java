package com.rubricai.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.submission.dto.SubmissionRequest;
import com.rubricai.submission.publish.EvalJobPublisher;
import com.rubricai.submission.publish.PendingSubmissionReconciler;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@ActiveProfiles({"test", "mock"})
class SubmissionPublishAndReconcileTest extends AbstractAuthTest {

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private PendingSubmissionReconciler reconciler;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private EvalJobPublisher publisher;

    private static final String STREAM = "eval.jobs";

    @BeforeEach
    void clean() {
        redis.delete(STREAM);
        reset(publisher);
    }

    private record Account(UUID id, String token) {
    }

    private Account account(String role) throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.fromString(json(register(email, PASSWORD, role)).get("id").asText());
        String token = json(login(email, PASSWORD)).get("accessToken").asText();
        return new Account(id, token);
    }

    private UUID createExamWithCompleteQuestion(Account teacher) throws Exception {
        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Chemistry 101"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        Map<String, Object> questionBody = new LinkedHashMap<>();
        questionBody.put("text", "Explain chemical bonding.");
        questionBody.put("modelAnswer", "Ionic and covalent bonds hold atoms together.");
        questionBody.put("keywords", List.of("covalent", "ionic"));
        questionBody.put("maxMarks", 10.0);

        String questionRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(questionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(questionRes).get("id").asText());

        Map<String, Object> criterionBody = Map.of("description", "Complete explanation", "maxMarks", 10.0);
        mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(criterionBody)))
                .andExpect(status().isCreated());

        return questionId;
    }

    @Test
    void publisherGapLeavesPublishedAtNullAndReconcilerRecoversIt() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createExamWithCompleteQuestion(teacher);

        // Force publisher to fail (simulate Redis failure during afterCommit)
        doReturn(null).when(publisher).publish(any(UUID.class), any());

        String key = "fail-key-" + UUID.randomUUID();
        String res = mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + student.token())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, "My answer"))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        UUID submissionId = UUID.fromString(objectMapper.readTree(res).get("id").asText());

        // Submission is in database with status PENDING and publishedAt == null
        Submission row = submissionRepository.findById(submissionId).orElseThrow();
        assertThat(row.getStatus()).isEqualTo(SubmissionStatus.PENDING);
        assertThat(row.getPublishedAt()).isNull();

        // Stream has 0 entries
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(0L);

        // Fresh submission (younger than 30s threshold) is NOT reconciled yet
        assertThat(reconciler.reconcile()).isEqualTo(0);
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(0L);

        // Age the submission so it qualifies for reconciliation (older than 30s)
        jdbc.update("UPDATE submissions SET created_at = created_at - interval '60 seconds' WHERE id = ?", submissionId);

        // Redis recovers: reset spy to call real implementation
        reset(publisher);

        // First reconciler run publishes the pending submission and sets published_at
        int published = reconciler.reconcile();
        assertThat(published).isEqualTo(1);

        Submission recovered = submissionRepository.findById(submissionId).orElseThrow();
        assertThat(recovered.getPublishedAt()).isNotNull();
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(1L);

        // Second reconciler run publishes nothing
        int secondRun = reconciler.reconcile();
        assertThat(secondRun).isEqualTo(0);
        assertThat(redis.opsForStream().size(STREAM)).isEqualTo(1L);
    }
}
