package com.rubricai.submission.publish;

import com.rubricai.common.config.ReconcilerProperties;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Periodically searches for submissions stuck in {@code PENDING} with {@code published_at == null}
 * (e.g. because Redis was temporarily unavailable when the submission transaction committed) and
 * publishes them to the job stream.
 */
@Component
public class PendingSubmissionReconciler {

    private static final Logger log = LoggerFactory.getLogger(PendingSubmissionReconciler.class);

    private final SubmissionRepository submissions;
    private final EvalJobPublisher publisher;
    private final ReconcilerProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PendingSubmissionReconciler(SubmissionRepository submissions,
                                       EvalJobPublisher publisher,
                                       ReconcilerProperties properties,
                                       Clock clock,
                                       PlatformTransactionManager txManager) {
        this.submissions = submissions;
        this.publisher = publisher;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "${rubricai.reconciler.fixed-delay-ms:10000}")
    public void scheduledReconcile() {
        if (!properties.schedulerEnabled()) {
            return;
        }
        reconcile();
    }

    /**
     * Publishes any pending submissions that have never been published and are older than
     * the configured age threshold.
     *
     * @return the number of submissions successfully published in this run
     */
    public int reconcile() {
        Instant cutoff = clock.instant().minusSeconds(properties.ageThresholdSeconds());
        List<Submission> pending = submissions.findPendingUnpublished(cutoff);
        if (pending.isEmpty()) {
            return 0;
        }

        int publishedCount = 0;
        for (Submission s : pending) {
            String traceId = "reconcile-" + UUID.randomUUID();
            RecordId recordId = publisher.publish(s.getId(), traceId);
            if (recordId != null) {
                markPublished(s.getId());
                publishedCount++;
            }
        }
        log.info("Reconciler processed {} pending submissions, successfully published {}",
                pending.size(), publishedCount);
        return publishedCount;
    }

    public void markPublished(UUID submissionId) {
        tx.executeWithoutResult(status -> submissions.markPublished(submissionId, clock.instant()));
    }
}
