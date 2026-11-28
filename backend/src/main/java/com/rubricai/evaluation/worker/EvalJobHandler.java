package com.rubricai.evaluation.worker;

import com.rubricai.common.config.StreamProperties;
import com.rubricai.common.config.WorkerProperties;
import com.rubricai.common.error.NotFoundException;
import com.rubricai.common.error.UnprocessableEntityException;
import com.rubricai.common.web.TraceIdFilter;
import com.rubricai.evaluation.pipeline.EvaluationProcessor;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.submission.SubmissionStatus;
import com.rubricai.submission.SubmissionStatusService;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executes a single stream job attempt with idempotent skip on terminal states, conditional
 * {@code PROCESSING} transition, transactional {@link EvaluationProcessor} + {@code DONE} update,
 * post-commit {@code XACK}, and permanent/transient error routing to {@code eval.dlq}.
 */
@Component
public class EvalJobHandler {

    private static final Logger log = LoggerFactory.getLogger(EvalJobHandler.class);

    private final EvaluationProcessor processor;
    private final SubmissionStatusService submissionStatusService;
    private final DlqPublisher dlqPublisher;
    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private final WorkerProperties workerProps;
    private final TransactionTemplate tx;

    public EvalJobHandler(EvaluationProcessor processor,
                          SubmissionStatusService submissionStatusService,
                          DlqPublisher dlqPublisher,
                          StringRedisTemplate redis,
                          StreamProperties streamProps,
                          WorkerProperties workerProps,
                          PlatformTransactionManager txManager) {
        this.processor = processor;
        this.submissionStatusService = submissionStatusService;
        this.dlqPublisher = dlqPublisher;
        this.redis = redis;
        this.streamProps = streamProps;
        this.workerProps = workerProps;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Processes one delivery of a job from {@code eval.jobs}.
     *
     * @param record        stream entry
     * @param attemptNumber 1-based Redis delivery count for this attempt
     */
    public void handle(MapRecord<String, Object, Object> record, int attemptNumber) {
        RecordId recordId = record.getId();
        String entryId = recordId.getValue();
        Map<Object, Object> body = record.getValue();
        String rawSubmissionId = stringField(body, "submissionId");
        String traceId = stringField(body, "traceId");

        boolean mdcSet = false;
        if (traceId != null && !traceId.isBlank()) {
            MDC.put(TraceIdFilter.MDC_KEY, traceId);
            mdcSet = true;
        }
        try {
            UUID submissionId = parseSubmissionId(rawSubmissionId);
            if (submissionId == null) {
                dlqPublisher.publish(rawSubmissionId, attemptNumber,
                        "Invalid or missing submissionId in stream entry", entryId);
                acknowledge(recordId);
                return;
            }

            // 1. Check current submission state; terminal submissions are acked and skipped (duplicate delivery).
            Optional<SubmissionStatus> currentStatus = submissionStatusService.findStatus(submissionId);
            if (currentStatus.isEmpty()) {
                dlqPublisher.publish(submissionId.toString(), attemptNumber, "Submission not found", entryId);
                acknowledge(recordId);
                return;
            }
            if (isTerminal(currentStatus.get())) {
                log.debug("Skipping already terminal submission {} (status={}, entry={})",
                        submissionId, currentStatus.get(), entryId);
                acknowledge(recordId);
                return;
            }

            // Safety guard: never invoke EvaluationProcessor more than maxAttempts times even if an entry
            // remained unacked in the PEL at maxAttempts (e.g., due to a crash right before DLQ).
            if (attemptNumber > workerProps.maxAttempts()) {
                String msg = "Exhausted max attempts (" + workerProps.maxAttempts() + ") without ack";
                dlqPublisher.publish(submissionId.toString(), workerProps.maxAttempts(), msg, entryId);
                submissionStatusService.markFailed(submissionId, msg);
                acknowledge(recordId);
                return;
            }

            // 2. Conditional transition PENDING|PROCESSING -> PROCESSING and mirror delivery count to attempts.
            boolean transitioned = submissionStatusService.markProcessing(submissionId, attemptNumber);
            if (!transitioned) {
                Optional<SubmissionStatus> refreshed = submissionStatusService.findStatus(submissionId);
                if (refreshed.isEmpty()) {
                    dlqPublisher.publish(submissionId.toString(), attemptNumber, "Submission not found", entryId);
                    acknowledge(recordId);
                } else if (isTerminal(refreshed.get())) {
                    acknowledge(recordId);
                }
                return;
            }

            // 3 & 4. Run processor outside any DB transaction so no Hikari connection is held across
            // LLM or embedding network calls. EvaluationPersistenceService commits Evaluation +
            // CriterionScores + DONE in one transaction; test stubs fall back to markDone here.
            try {
                processor.process(submissionId);
                Optional<SubmissionStatus> afterProcess = submissionStatusService.findStatus(submissionId);
                if (afterProcess.isPresent() && afterProcess.get() == SubmissionStatus.DONE) {
                    acknowledge(recordId);
                    log.info("Completed submission {} on attempt {} (entry={})", submissionId, attemptNumber, entryId);
                } else {
                    Boolean committedDone = tx.execute(status -> {
                        boolean done = submissionStatusService.markDone(submissionId);
                        if (!done) {
                            status.setRollbackOnly();
                        }
                        return done;
                    });
                    if (Boolean.TRUE.equals(committedDone)) {
                        acknowledge(recordId);
                        log.info("Completed submission {} on attempt {} (entry={})", submissionId, attemptNumber, entryId);
                    } else {
                        Optional<SubmissionStatus> after = submissionStatusService.findStatus(submissionId);
                        if (after.isEmpty() || isTerminal(after.get())) {
                            acknowledge(recordId);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                handleFailure(submissionId, entryId, recordId, attemptNumber, ex);
            }
        } finally {
            if (mdcSet) {
                MDC.remove(TraceIdFilter.MDC_KEY);
            }
        }
    }

    private void handleFailure(UUID submissionId, String entryId, RecordId recordId,
                               int attemptNumber, RuntimeException ex) {
        String shortReason = buildShortError(ex);
        if (isPermanent(ex)) {
            log.error("Permanent evaluation failure for submission {} on attempt {} (entry={}): {}",
                    submissionId, attemptNumber, entryId, shortReason);
            dlqPublisher.publish(submissionId.toString(), attemptNumber, shortReason, entryId);
            submissionStatusService.markFailed(submissionId, shortReason);
            acknowledge(recordId);
            return;
        }

        // Transient failure: record short reason, then either DLQ if at maxAttempts or leave pending for reclaim.
        submissionStatusService.recordFailureReason(submissionId, shortReason);
        if (attemptNumber >= workerProps.maxAttempts()) {
            log.error("Transient evaluation failure exhausted max attempts ({}/{}) for submission {} (entry={}): {}",
                    attemptNumber, workerProps.maxAttempts(), submissionId, entryId, shortReason);
            dlqPublisher.publish(submissionId.toString(), attemptNumber, shortReason, entryId);
            submissionStatusService.markFailed(submissionId, shortReason);
            acknowledge(recordId);
            return;
        }

        log.warn("Transient evaluation failure for submission {} on attempt {}/{} (entry={}); leaving pending: {}",
                submissionId, attemptNumber, workerProps.maxAttempts(), entryId, shortReason);
    }

    private void acknowledge(RecordId recordId) {
        try {
            redis.opsForStream().acknowledge(streamProps.jobStream(), streamProps.consumerGroup(), recordId);
        } catch (RuntimeException ex) {
            log.warn("Failed to XACK entry {} on stream {}: {}",
                    recordId, streamProps.jobStream(), ex.getClass().getSimpleName());
        }
    }

    private static boolean isTerminal(SubmissionStatus status) {
        return status == SubmissionStatus.DONE || status == SubmissionStatus.FAILED;
    }

    private static boolean isPermanent(Throwable ex) {
        Throwable cursor = ex;
        int depth = 0;
        while (cursor != null && depth < 10) {
            if (cursor instanceof PermanentLlmException
                    || cursor instanceof NotFoundException
                    || cursor instanceof UnprocessableEntityException) {
                return true;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }

    private static UUID parseSubmissionId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.strip());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String stringField(Map<Object, Object> body, String key) {
        if (body == null) {
            return null;
        }
        Object val = body.get(key);
        return val != null ? val.toString() : null;
    }

    private static String buildShortError(Throwable ex) {
        String type = ex.getClass().getSimpleName();
        String message = ex.getMessage();
        String combined = (message == null || message.isBlank()) ? type : type + ": " + message;
        return SubmissionStatusService.sanitizeAndTruncate(combined);
    }
}
