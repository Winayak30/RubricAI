package com.rubricai.submission;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Exposes conditional submission status transitions to the evaluation worker without leaking the
 * {@link Submission} entity or creating a dependency from {@code submission} to {@code evaluation}.
 */
@Service
public class SubmissionStatusService {

    public static final int MAX_FAILURE_REASON_LENGTH = 300;

    private final SubmissionRepository submissions;
    private final Clock clock;
    private final TransactionTemplate requiresNewTx;
    private final TransactionTemplate readOnlyTx;

    public SubmissionStatusService(SubmissionRepository submissions,
                                   Clock clock,
                                   PlatformTransactionManager txManager) {
        this.submissions = submissions;
        this.clock = clock;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
    }

    public Optional<SubmissionStatus> findStatus(UUID submissionId) {
        return readOnlyTx.execute(status -> submissions.findStatusById(submissionId));
    }

    public Optional<SubmissionWorkItem> findWorkItem(UUID submissionId) {
        return readOnlyTx.execute(status -> submissions.findWorkItemById(submissionId));
    }

    /**
     * Marks {@code injection_flag = true} inside the caller's active transaction so it commits
     * atomically with the evaluation and criterion rows.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markInjectionFlagged(UUID submissionId) {
        submissions.markInjectionFlagged(submissionId, clock.instant());
    }

    /**
     * Conditionally transitions a submission from {@code PENDING} or {@code PROCESSING} to {@code PROCESSING}
     * and mirrors the Redis delivery count to {@code attempts}.
     *
     * @return {@code true} if the row was updated, {@code false} if missing or already terminal ({@code DONE}/{@code FAILED})
     */
    public boolean markProcessing(UUID submissionId, int attempts) {
        Integer updated = requiresNewTx.execute(
                status -> submissions.markProcessing(submissionId, attempts, clock.instant()));
        return updated != null && updated > 0;
    }

    /**
     * Marks a {@code PROCESSING} submission as {@code DONE} inside the caller's active transaction so
     * evaluation writes and status transition commit atomically before {@code XACK}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean markDone(UUID submissionId) {
        return submissions.markDone(submissionId, clock.instant()) > 0;
    }

    /**
     * Records a short failure reason (truncated to 500 characters) on a non-terminal submission while
     * leaving its stream entry pending for retry.
     */
    public void recordFailureReason(UUID submissionId, String failureReason) {
        String truncated = sanitizeAndTruncate(failureReason);
        requiresNewTx.executeWithoutResult(
                status -> submissions.recordFailureReason(submissionId, truncated, clock.instant()));
    }

    /**
     * Conditionally transitions a non-terminal submission to {@code FAILED} when moving to the DLQ.
     */
    public boolean markFailed(UUID submissionId, String failureReason) {
        String truncated = sanitizeAndTruncate(failureReason);
        Integer updated = requiresNewTx.execute(
                status -> submissions.markFailed(submissionId, truncated, clock.instant()));
        return updated != null && updated > 0;
    }

    public static String sanitizeAndTruncate(String reason) {
        if (reason == null || reason.isBlank()) {
            return "Unknown evaluation error";
        }
        String singleLine = reason.replace('\r', ' ').replace('\n', ' ').strip();
        if (singleLine.length() <= MAX_FAILURE_REASON_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_FAILURE_REASON_LENGTH);
    }
}
