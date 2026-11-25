package com.rubricai.submission.publish;

import com.rubricai.submission.SubmissionRepository;
import java.time.Clock;
import java.util.UUID;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Coordinates publishing an evaluation job to Redis and recording {@code published_at} in the database.
 */
@Service
public class SubmissionPublisherService {

    private final EvalJobPublisher publisher;
    private final SubmissionRepository submissions;
    private final Clock clock;
    private final TransactionTemplate tx;

    public SubmissionPublisherService(EvalJobPublisher publisher,
                                      SubmissionRepository submissions,
                                      Clock clock,
                                      PlatformTransactionManager txManager) {
        this.publisher = publisher;
        this.submissions = submissions;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Publishes to Redis and updates {@code published_at} on success. If publishing fails,
     * {@code published_at} remains null and the reconciler will retry publishing later.
     */
    public void publishAndMark(UUID submissionId, String traceId) {
        RecordId recordId = publisher.publish(submissionId, traceId);
        if (recordId != null) {
            markPublished(submissionId);
        }
    }

    public void markPublished(UUID submissionId) {
        tx.executeWithoutResult(status -> submissions.markPublished(submissionId, clock.instant()));
    }
}
