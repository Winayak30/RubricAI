package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration for the Redis Streams evaluation worker, retry backoff, and orphan reclaim.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.worker")
public record WorkerProperties(
        boolean enabled,
        @NotBlank(message = "consumerName must not be blank") String consumerName,
        @Min(value = 1, message = "batchSize must be at least 1") int batchSize,
        @Min(value = 1, message = "blockTimeoutMs must be at least 1") long blockTimeoutMs,
        @Min(value = 1, message = "poolSize must be at least 1") int poolSize,
        @Min(value = 1, message = "maxAttempts must be at least 1") int maxAttempts,
        @Min(value = 1, message = "backoffBaseMs must be at least 1") long backoffBaseMs,
        @Min(value = 1, message = "backoffCapMs must be at least 1") long backoffCapMs,
        @Min(value = 50, message = "reclaimIntervalMs must be at least 50") long reclaimIntervalMs,
        @Min(value = 1, message = "orphanIdleMs must be at least 1") long orphanIdleMs) {

    public WorkerProperties {
        if (consumerName == null || consumerName.isBlank()) {
            consumerName = defaultConsumerName();
        }
    }

    public Duration blockTimeout() {
        return Duration.ofMillis(blockTimeoutMs);
    }

    public Duration orphanIdle() {
        return Duration.ofMillis(orphanIdleMs);
    }

    private static String defaultConsumerName() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException ex) {
            host = "worker";
        }
        String sanitized = host.replaceAll("[^A-Za-z0-9._-]", "-");
        if (sanitized.isBlank()) {
            sanitized = "worker";
        }
        return sanitized + "-" + UUID.randomUUID();
    }
}
