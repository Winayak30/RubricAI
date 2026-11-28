package com.rubricai.evaluation.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.evaluation.pipeline.EvaluationProcessor;
import com.rubricai.llm.TransientLlmException;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import com.rubricai.submission.SubmissionStatus;
import com.rubricai.submission.dto.SubmissionRequest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles({"test", "mock"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "rubricai.worker.enabled=true",
        "rubricai.worker.batch-size=5",
        "rubricai.worker.block-timeout-ms=100",
        "rubricai.worker.pool-size=1",
        "rubricai.worker.max-attempts=3",
        "rubricai.worker.backoff-base-ms=5000",
        "rubricai.worker.backoff-cap-ms=10000",
        "rubricai.worker.reclaim-interval-ms=5000",
        "rubricai.worker.orphan-idle-ms=120000"
})
class WorkerGracefulShutdownTest extends AbstractAuthTest {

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
        if (!consumer.isRunning()) {
            consumer.start();
        }
    }

    @AfterEach
    void ensureRestarted() {
        if (!consumer.isRunning()) {
            consumer.start();
        }
    }

    private String tokenFor(String role) throws Exception {
        String email = uniqueEmail();
        register(email, PASSWORD, role);
        return json(login(email, PASSWORD)).get("accessToken").asText();
    }

    @Test
    void gracefulShutdownStopsReadingFinishesInFlightAndLeavesUnackedPending() throws Exception {
        String teacherToken = tokenFor("TEACHER");
        String studentToken = tokenFor("STUDENT");

        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Shutdown Exam"))))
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

        CountDownLatch inFlightStarted = new CountDownLatch(1);
        CountDownLatch allowFinish = new CountDownLatch(1);

        doAnswer(inv -> {
            inFlightStarted.countDown();
            allowFinish.await(10, TimeUnit.SECONDS);
            // Throw transient so the in-flight job completes its failure update without acking.
            throw new TransientLlmException("transient during shutdown");
        }).when(processor).process(any(UUID.class));

        String res1 = mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + studentToken)
                        .header("Idempotency-Key", "shutdown-1-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, "In flight answer."))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID id1 = UUID.fromString(objectMapper.readTree(res1).get("id").asText());

        await().atMost(Duration.ofSeconds(10)).until(() -> inFlightStarted.getCount() == 0);

        CompletableFuture<Void> stopFuture = CompletableFuture.runAsync(() -> consumer.stop());
        // Stop waits for the in-flight job to finish; release the latch now.
        assertThat(stopFuture.isDone()).isFalse();
        allowFinish.countDown();
        stopFuture.get(15, TimeUnit.SECONDS);

        assertThat(consumer.isRunning()).isFalse();

        // In-flight job finished its attempt and remained unacked in PEL
        Submission sub1 = submissionRepository.findById(id1).orElseThrow();
        assertThat(sub1.getStatus()).isEqualTo(SubmissionStatus.PROCESSING);
        assertThat(sub1.getAttempts()).isEqualTo(1);
        assertThat(sub1.getFailureReason()).contains("TransientLlmException");

        PendingMessagesSummary pending = redis.opsForStream().pending(JOB_STREAM, GROUP);
        assertThat(pending != null ? pending.getTotalPendingMessages() : 0L).isEqualTo(1L);

        // New submission after shutdown is not read
        String res2 = mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + studentToken)
                        .header("Idempotency-Key", "shutdown-2-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, "Post-shutdown answer."))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID id2 = UUID.fromString(objectMapper.readTree(res2).get("id").asText());

        Submission sub2 = submissionRepository.findById(id2).orElseThrow();
        assertThat(sub2.getStatus()).isEqualTo(SubmissionStatus.PENDING);
        verify(processor, never()).process(id2);
    }
}
