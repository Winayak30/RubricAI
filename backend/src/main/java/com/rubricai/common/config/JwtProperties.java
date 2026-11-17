package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * JWT settings. Validated at startup so a missing or weak secret stops the app instead of
 * silently running with an unsafe key.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.jwt")
public record JwtProperties(
        @NotBlank(message = "JWT_SECRET must be set")
        @Size(min = 32, message = "JWT_SECRET must be at least 32 characters")
        String secret,
        @Min(value = 1, message = "JWT_TTL_MINUTES must be at least 1")
        long ttlMinutes) {
}
