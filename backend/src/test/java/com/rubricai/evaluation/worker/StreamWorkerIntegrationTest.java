package com.rubricai.evaluation.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rubricai.auth.AbstractAuthTest;
import com.rubricai.common.error.NotFoundException;
import com.rubricai.common.error.UnprocessableEntityException;
import com.rubricai.evaluation.pipeline.EvaluationProcessor;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import com.rubricai.submission.SubmissionStatus;
import com.rubricai.submission.dto.SubmissionRequest;
import com.rubricai.submission.publish.EvalJobPublisher;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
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
        "rubricai.worker.batch-size=10",
        "rubricai.worker.block-timeout-ms=100",
        "rubricai.worker.pool-size=2",
        "rubricai.worker.max-attempts=3",
        "rubricai.worker.backoff-base-ms=300",
        "rubricai.worker.backoff-cap-ms=1500",
        "rubricai.worker.reclaim-interval-ms=50",
        "rubricai.worker.orphan-idle-ms=400"
})
class StreamWorkerIntegrationTest extends AbstractAuthTest {

    private static final String JOB_STREAM = "eval.jobs";
    private static final String DLQ_STREAM = "eval.dlq";
    private static final String GROUP = "eval-workers";

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private StreamInitializer streamInitializer;

    @Autowired
    private EvalStreamConsumer consumer;

    @Autowired
    private EvalJobPublisher publisher;

    @MockitoBean
    private EvaluationProcessor processor;

    @BeforeEach
    void resetStreamsAndStub() {
        reset(processor);
        doNothing().when(processor).process(any(UUID.class));
        // Clear pending entries and streams cleanly, then re-initialize group so consumer stays healthy.
        redis.delete(JOB_STREAM);
        redis.delete(DLQ_STREAM);
        streamInitializer.ensureGroupExists();
    }

    private record Account(UUID id, String token) {
    }

    private Account account(String role) throws Exception {
        String email = uniqueEmail();
        UUID id = UUID.fromString(json(register(email, PASSWORD, role)).get("id").asText());
        String token = json(login(email, PASSWORD)).get("accessToken").asText();
        return new Account(id, token);
    }

    private UUID createCompleteQuestion(Account teacher) throws Exception {
        String examRes = mockMvc.perform(post("/api/exams")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Worker Test Exam"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID examId = UUID.fromString(objectMapper.readTree(examRes).get("id").asText());

        Map<String, Object> questionBody = new LinkedHashMap<>();
        questionBody.put("text", "Explain osmosis.");
        questionBody.put("modelAnswer", "Movement of water across a semi-permeable membrane.");
        questionBody.put("keywords", List.of("water", "membrane"));
        questionBody.put("maxMarks", 10.0);

        String questionRes = mockMvc.perform(post("/api/exams/" + examId + "/questions")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(questionBody)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID questionId = UUID.fromString(objectMapper.readTree(questionRes).get("id").asText());

        mockMvc.perform(post("/api/questions/" + questionId + "/criteria")
                        .header("Authorization", "Bearer " + teacher.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("description", "Concept", "maxMarks", 10.0))))
                .andExpect(status().isCreated());
        return questionId;
    }

    private UUID submitAnswer(Account student, UUID questionId, String answer) throws Exception {
        String res = mockMvc.perform(post("/api/submissions")
                        .header("Authorization", "Bearer " + student.token())
                        .header("Idempotency-Key", "worker-key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SubmissionRequest(questionId, answer))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(res).get("id").asText());
    }

    private long pendingCount() {
        PendingMessagesSummary summary = redis.opsForStream().pending(JOB_STREAM, GROUP);
        return summary != null ? summary.getTotalPendingMessages() : 0L;
    }

    @Test
    void happyPathConsumesMarksDoneAndAcks() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        UUID submissionId = submitAnswer(student, questionId, "Water moves from high to low water potential.");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.DONE);
            assertThat(sub.getAttempts()).isEqualTo(1);
            assertThat(sub.getFailureReason()).isNull();
            assertThat(pendingCount()).isZero();
        });

        verify(processor, times(1)).process(submissionId);
        assertThat(redis.opsForStream().size(DLQ_STREAM)).isZero();
    }

    @Test
    void retryTimingShowsGrowingGapsBetweenAttempts() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        List<Long> attemptNanos = Collections.synchronizedList(new ArrayList<>());
        doAnswer(inv -> {
            attemptNanos.add(System.nanoTime());
            throw new TransientLlmException("simulated timeout");
        }).when(processor).process(any(UUID.class));

        UUID submissionId = submitAnswer(student, questionId, "Answer experiencing transient delays.");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.FAILED);
            assertThat(sub.getAttempts()).isEqualTo(3);
            assertThat(attemptNanos).hasSize(3);
            assertThat(pendingCount()).isZero();
        });

        long gap12Ms = Duration.ofNanos(attemptNanos.get(1) - attemptNanos.get(0)).toMillis();
        long gap23Ms = Duration.ofNanos(attemptNanos.get(2) - attemptNanos.get(1)).toMillis();
        // Base = 300ms (attempt 1 -> 2 >= ~300ms minus DB setup), attempt 2 -> 3 = 600ms, so gap23 > gap12.
        assertThat(gap12Ms).isGreaterThanOrEqualTo(200L);
        assertThat(gap23Ms).isGreaterThanOrEqualTo(500L);
        assertThat(gap23Ms).isGreaterThan(gap12Ms);
    }

    @Test
    void failOnceThenSucceedMarksDoneWithTwoAttempts() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        AtomicInteger calls = new AtomicInteger(0);
        doAnswer(inv -> {
            if (calls.incrementAndGet() == 1) {
                throw new TransientLlmException("temporary 503");
            }
            return null;
        }).when(processor).process(any(UUID.class));

        UUID submissionId = submitAnswer(student, questionId, "Retry success answer.");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.DONE);
            assertThat(sub.getAttempts()).isEqualTo(2);
            assertThat(sub.getFailureReason()).isNull();
            assertThat(pendingCount()).isZero();
        });

        verify(processor, times(2)).process(submissionId);
        assertThat(redis.opsForStream().size(DLQ_STREAM)).isZero();
    }

    @Test
    void threeTransientFailuresSendToDlqWithAllFieldsAndAckOriginal() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        String longError = "provider failure " + "x".repeat(600);
        doThrow(new TransientLlmException(longError)).when(processor).process(any(UUID.class));

        UUID submissionId = submitAnswer(student, questionId, "Answer exhausting retries.");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.FAILED);
            assertThat(sub.getAttempts()).isEqualTo(3);
            assertThat(sub.getFailureReason()).isNotBlank();
            assertThat(sub.getFailureReason().length()).isLessThanOrEqualTo(300);
            assertThat(pendingCount()).isZero();
            assertThat(redis.opsForStream().size(DLQ_STREAM)).isEqualTo(1L);
        });

        verify(processor, times(3)).process(submissionId);

        List<MapRecord<String, Object, Object>> dlqEntries =
                redis.opsForStream().range(DLQ_STREAM, Range.unbounded());
        assertThat(dlqEntries).hasSize(1);
        Map<Object, Object> fields = dlqEntries.get(0).getValue();
        assertThat(fields.get("submissionId")).isEqualTo(submissionId.toString());
        assertThat(fields.get("attempts")).isEqualTo("3");
        assertThat(fields.get("lastError").toString()).contains("TransientLlmException");
        assertThat(fields.get("lastError").toString().length()).isLessThanOrEqualTo(300);
        assertThat(fields.get("failedAt").toString()).isNotBlank();
        assertThat(fields.get("originalEntryId").toString()).isNotBlank();
    }

    @Test
    void permanentErrorsGoStraightToDlqOnFirstAttempt() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        List<RuntimeException> permanentCases = List.of(
                new PermanentLlmException("bad request 400"),
                new NotFoundException("Question not found"),
                new UnprocessableEntityException("Incomplete rubric"));

        for (int i = 0; i < permanentCases.size(); i++) {
            RuntimeException ex = permanentCases.get(i);
            reset(processor);
            doThrow(ex).when(processor).process(any(UUID.class));

            UUID submissionId = submitAnswer(student, questionId, "Permanent fail answer " + i);
            long expectedDlqSize = i + 1L;

            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                Submission sub = submissionRepository.findById(submissionId).orElseThrow();
                assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.FAILED);
                assertThat(sub.getAttempts()).isEqualTo(1);
                assertThat(sub.getFailureReason()).contains(ex.getClass().getSimpleName());
                assertThat(pendingCount()).isZero();
                assertThat(redis.opsForStream().size(DLQ_STREAM)).isEqualTo(expectedDlqSize);
            });

            verify(processor, times(1)).process(submissionId);
        }
    }

    @Test
    void crashRecoveryReclaimsOrphanedEntryAfterIdleTimeAndProcessesOnce() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        // Pause our consumer briefly so a simulated dead consumer can read and abandon the entry.
        consumer.stop();
        UUID submissionId;
        try {
            submissionId = submitAnswer(student, questionId, "Orphaned submission payload.");
            List<MapRecord<String, Object, Object>> claimedByDead = redis.opsForStream().read(
                    Consumer.from(GROUP, "crashed-worker-dead-1"),
                    StreamReadOptions.empty().count(1),
                    StreamOffset.create(JOB_STREAM, ReadOffset.lastConsumed()));
            assertThat(claimedByDead).hasSize(1);
            assertThat(pendingCount()).isEqualTo(1L);
        } finally {
            consumer.start();
        }

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.DONE);
            assertThat(sub.getAttempts()).isEqualTo(2);
            assertThat(pendingCount()).isZero();
        });

        verify(processor, times(1)).process(submissionId);
    }

    @Test
    void duplicateDeliveryProcessesOnceAndAcksSecondDelivery() throws Exception {
        Account teacher = account("TEACHER");
        Account student = account("STUDENT");
        UUID questionId = createCompleteQuestion(teacher);

        UUID submissionId = submitAnswer(student, questionId, "Duplicate delivery answer.");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Submission sub = submissionRepository.findById(submissionId).orElseThrow();
            assertThat(sub.getStatus()).isEqualTo(SubmissionStatus.DONE);
            assertThat(pendingCount()).isZero();
        });

        // Publish a duplicate stream message for the same submissionId
        publisher.publish(submissionId, "dup-trace-1");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(redis.opsForStream().size(JOB_STREAM)).isGreaterThanOrEqualTo(2L);
            assertThat(pendingCount()).isZero();
        });

        // Processor must still have run only once across both deliveries
        verify(processor, times(1)).process(submissionId);
        assertThat(redis.opsForStream().size(DLQ_STREAM)).isZero();
    }

    @Test
    void streamInitializerIsIdempotent() {
        streamInitializer.ensureGroupExists();
        streamInitializer.ensureGroupExists();

        var groups = redis.opsForStream().groups(JOB_STREAM);
        assertThat(groups).isNotNull();
        assertThat(groups.stream().anyMatch(g -> GROUP.equals(g.groupName()))).isTrue();
    }
}
