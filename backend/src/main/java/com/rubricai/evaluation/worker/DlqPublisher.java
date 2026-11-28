package com.rubricai.evaluation.worker;

import com.rubricai.common.config.StreamProperties;
import com.rubricai.submission.SubmissionStatusService;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes permanently failed or retry-exhausted evaluation jobs to the dead-letter stream ({@code eval.dlq})
 * with approximate {@code MAXLEN ~} trimming.
 */
@Component
public class DlqPublisher {

    private static final Logger log = LoggerFactory.getLogger(DlqPublisher.class);

    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private final Clock clock;

    public DlqPublisher(StringRedisTemplate redis, StreamProperties streamProps, Clock clock) {
        this.redis = redis;
        this.streamProps = streamProps;
        this.clock = clock;
    }

    public RecordId publish(String submissionId, int attempts, String lastError, String originalEntryId) {
        Instant failedAt = clock.instant();
        String safeError = SubmissionStatusService.sanitizeAndTruncate(lastError);
        Map<String, String> payload = Map.of(
                "submissionId", submissionId != null ? submissionId : "unknown",
                "attempts", String.valueOf(attempts),
                "lastError", safeError,
                "failedAt", failedAt.toString(),
                "originalEntryId", originalEntryId != null ? originalEntryId : "");

        MapRecord<String, String, String> record = MapRecord.create(streamProps.dlqStream(), payload);
        XAddOptions options = XAddOptions.maxlen(streamProps.dlqMaxLen()).approximateTrimming(true);
        RecordId dlqId = redis.opsForStream().add(record, options);
        log.error("Sent submission {} to DLQ '{}' (dlqEntryId={}, originalEntryId={}, attempts={}): {}",
                submissionId, streamProps.dlqStream(), dlqId, originalEntryId, attempts, safeError);
        return dlqId;
    }
}
