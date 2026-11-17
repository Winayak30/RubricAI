package com.rubricai.common.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Redis rate-limit rules, set in application.yml. Each rule allows {@code maxAttempts} requests per
 * {@code windowSeconds}. Only login is limited so far; the submission rule is added with ST-4.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.rate-limit")
public record RateLimitProperties(@Valid @NotNull Rule login) {

    public record Rule(
            @Min(value = 1, message = "maxAttempts must be at least 1") int maxAttempts,
            @Min(value = 1, message = "windowSeconds must be at least 1") long windowSeconds) {

        public Duration window() {
            return Duration.ofSeconds(windowSeconds);
        }
    }
}
