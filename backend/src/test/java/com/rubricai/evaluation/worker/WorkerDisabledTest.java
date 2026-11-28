package com.rubricai.evaluation.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.evaluation.pipeline.EvaluationProcessor;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import com.rubricai.submission.SubmissionStatus;
import com.rubricai.submission.dto.SubmissionRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles({"test", "mock"})
@TestPropertySource(properties = {
        "rubricai.worker.enabled=false"
})
class WorkerDisabledTest extends AbstractAuthTest {

    private static final String JOB_STREAM = "eval.jobs";
    private static final String GROUP = "eval-workers";

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private StreamInitializer streamInitializer;

    @Autowired
    private EvalStreamConsumer consumer;

    @Autowired
    private SubmissionRepository submissionRepository;

    @MockitoBean
    private EvaluationProcessor processor;

    @BeforeEach
    void resetStream() {
        redis.delete(JOB_STREAM);
        streamInitializer.ensureGroupExists();
    }

    private String tokenFor(String role) throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, role);
        return json(login(email, PASSWORD)).get("accessToken").asText();
    }

    @Test
    void whenWorkerDisabledNothingIsConsumed() throws Exception {
        assertThat(consumer.isRunning()).isFalse();

        String teacherToken = tokenFor("TEACHER");
        String studentToken = tokenFor("STUDENT");

        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Disabled Worker Exam"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        Map<String, Object> qBody = new LinkedHashMap<>();
        qBody.put("text", "Question text");
        qBody.put("modelAnswer", "Model answer");
        qBody.put("keywords", List.of("model"));
        qBody.put("maxMarks", 5.0);
        String qRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(qBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(qRes).get("id").asText());

        mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Criterion", "maxMarks", 5.0))))
                .andExpect(status().isCreated());

        String subRes = mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + studentToken)
                        .header("Idempotency-Key", "disabled-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, "Student answer."))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID submissionId = UUID.fromString(objectMapper.readTree(subRes).get("id").asText());

        PendingMessagesSummary pending = redis.opsForStream().pending(JOB_STREAM, GROUP);
        assertThat(pending != null ? pending.getTotalPendingMessages() : 0L).isZero();
        assertThat(redis.opsForStream().size(JOB_STREAM)).isEqualTo(1L);

        Submission sub = submissionRepository.findById(submissionId).orElseThrow();
        assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.PENDING);
        verifyNoInteractions(processor);
    }
}
