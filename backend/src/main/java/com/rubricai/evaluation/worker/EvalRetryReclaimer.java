package com.rubricai.evaluation.worker;

import com.rubricai.common.config.StreamProperties;
import com.rubricai.common.config.WorkerProperties;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically inspects the Redis Stream Pending Entries List (PEL) via {@code XPENDING} and reclaims
 * eligible entries via {@code XCLAIM}:
 * <ul>
 *   <li>Entries owned by this consumer wait for exponential backoff {@code base * 2^(deliveryCount - 1)} (capped).</li>
 *   <li>Entries owned by other consumers (crash recovery) wait for at least {@code orphanIdleMs}.</li>
 *   <li>Entries currently in flight in this JVM are skipped.</li>
 * </ul>
 *
 * <p>Reclaimed entries are handed to the same {@link EvalStreamConsumer} worker pool so concurrency
 * bounds and graceful shutdown apply uniformly.
 */
@Component
public class EvalRetryReclaimer {

    private static final Logger log = LoggerFactory.getLogger(EvalRetryReclaimer.class);

    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private final WorkerProperties workerProps;
    private final EvalStreamConsumer consumer;

    public EvalRetryReclaimer(StringRedisTemplate redis,
                              StreamProperties streamProps,
                              WorkerProperties workerProps,
                              EvalStreamConsumer consumer) {
        this.redis = redis;
        this.streamProps = streamProps;
        this.workerProps = workerProps;
        this.consumer = consumer;
    }

    @Scheduled(fixedDelayString = "${rubricai.worker.reclaim-interval-ms:1000}")
    public void scheduledReclaim() {
        if (!workerProps.enabled() || !consumer.isRunning()) {
            return;
        }
        reclaimEligible();
    }

    /**
     * Scans pending entries and reclaims any whose idle time satisfies either backoff (own entries)
     * or orphan idle time (entries owned by other consumers).
     *
     * @return number of entries reclaimed and dispatched in this pass
     */
    public int reclaimEligible() {
        PendingMessages pending;
        try {
            pending = redis.opsForStream().pending(
                    streamProps.jobStream(),
                    streamProps.consumerGroup(),
                    Range.unbounded(),
                    workerProps.batchSize());
        } catch (RuntimeException ex) {
            log.warn("Failed to query XPENDING on stream '{}': {}",
                    streamProps.jobStream(), ex.getClass().getSimpleName());
            return 0;
        }

        if (pending == null || pending.isEmpty()) {
            return 0;
        }

        int reclaimedCount = 0;
        String myConsumer = workerProps.consumerName();

        for (PendingMessage message : pending) {
            if (!consumer.isRunning()) {
                break;
            }
            RecordId recordId = message.getId();
            if (consumer.isInFlight(recordId)) {
                continue;
            }

            long priorDeliveries = message.getTotalDeliveryCount();
            long backoffMs = BackoffCalculator.delayMs(
                    priorDeliveries, workerProps.backoffBaseMs(), workerProps.backoffCapMs());
            boolean ownedByOther = !myConsumer.equals(message.getConsumerName());
            long requiredIdleMs = ownedByOther
                    ? Math.max(workerProps.orphanIdleMs(), backoffMs)
                    : backoffMs;

            long idleMs = message.getElapsedTimeSinceLastDelivery().toMillis();
            if (idleMs < requiredIdleMs) {
                continue;
            }

            List<MapRecord<String, Object, Object>> claimed;
            try {
                // XCLAIM atomically enforces minIdleTime in Redis and increments the PEL delivery count by 1.
                claimed = redis.opsForStream().claim(
                        streamProps.jobStream(),
                        streamProps.consumerGroup(),
                        myConsumer,
                        Duration.ofMillis(requiredIdleMs),
                        recordId);
            } catch (RuntimeException ex) {
                log.warn("Failed to XCLAIM entry {} on stream '{}': {}",
                        recordId, streamProps.jobStream(), ex.getClass().getSimpleName());
                continue;
            }

            if (claimed == null || claimed.isEmpty()) {
                continue;
            }

            // If priorDeliveries was already >= maxAttempts (e.g., crash before DLQ), pass maxAttempts + 1
            // so EvalJobHandler routes straight to DLQ without invoking EvaluationProcessor again.
            int nextAttempt = priorDeliveries >= workerProps.maxAttempts()
                    ? workerProps.maxAttempts() + 1
                    : (int) priorDeliveries + 1;

            for (MapRecord<String, Object, Object> record : claimed) {
                if (consumer.tryDispatch(record, nextAttempt)) {
                    reclaimedCount++;
                    log.debug("Reclaimed entry {} (previousOwner={}, priorDeliveries={}, nextAttempt={})",
                            record.getId(), message.getConsumerName(), priorDeliveries, nextAttempt);
                }
            }
        }
        return reclaimedCount;
    }
}
