package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration for the pending submission reconciler background job.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.reconciler")
public record ReconcilerProperties(
        boolean schedulerEnabled,
        @Min(value = 1, message = "ageThresholdSeconds must be at least 1") long ageThresholdSeconds,
        @Min(value = 100, message = "fixedDelayMs must be at least 100") long fixedDelayMs) {

    public ReconcilerProperties {
        if (ageThresholdSeconds <= 0) {
            ageThresholdSeconds = 30;
        }
        if (fixedDelayMs <= 0) {
            fixedDelayMs = 10000;
        }
    }

    public Duration ageThreshold() {
        return Duration.ofSeconds(ageThresholdSeconds);
    }
}
