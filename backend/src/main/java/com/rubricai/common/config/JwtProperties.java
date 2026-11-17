package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * JWT settings. The secret's minimum length is enforced by {@code JwtSecretStartupCheck}, which is
 * skipped under the {@code test} profile, so it is not a bean-validation rule here.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.jwt")
public record JwtProperties(
        @NotBlank(message = "JWT_SECRET must be set")
        String secret,
        @Min(value = 1, message = "JWT_TTL_MINUTES must be at least 1")
        long ttlMinutes) {
}
