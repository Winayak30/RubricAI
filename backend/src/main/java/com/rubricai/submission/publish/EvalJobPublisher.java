package com.rubricai.submission.publish;

import com.rubricai.common.config.StreamProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes evaluation jobs to Redis Streams (eval.jobs).
 */
@Component
public class EvalJobPublisher {

    private static final Logger log = LoggerFactory.getLogger(EvalJobPublisher.class);

    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private final Clock clock;

    public EvalJobPublisher(StringRedisTemplate redis, StreamProperties streamProps, Clock clock) {
        this.redis = redis;
        this.streamProps = streamProps;
        this.clock = clock;
    }

    /**
     * Publishes a job record to the Redis stream.
     *
     * @param submissionId the ID of the submission
     * @param traceId the trace ID for distributed tracing
     * @return the RecordId on success, or null if Redis failed
     */
    public RecordId publish(UUID submissionId, String traceId) {
        Instant enqueuedAt = clock.instant();
        Map<String, String> payload = Map.of(
                "submissionId", submissionId.toString(),
                "enqueuedAt", enqueuedAt.toString(),
                "traceId", traceId != null ? traceId : "");

        try {
            MapRecord<String, String, String> record = MapRecord.create(streamProps.jobStream(), payload);
            RecordId recordId = redis.opsForStream().add(record);
            if (streamProps.maxLen() > 0) {
                redis.opsForStream().trim(streamProps.jobStream(), streamProps.maxLen(), true);
            }
            log.info("Published evaluation job for submission {} to stream {} with id {}",
                    submissionId, streamProps.jobStream(), recordId);
            return recordId;
        } catch (Exception ex) {
            log.warn("Failed to publish evaluation job for submission {}: {}", submissionId, ex.getMessage());
            return null;
        }
    }
}
