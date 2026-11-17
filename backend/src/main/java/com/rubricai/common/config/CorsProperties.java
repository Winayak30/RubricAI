package com.rubricai.common.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The single browser origin allowed to call the API (FRONTEND_ORIGIN). A wildcard is rejected on
 * purpose: CORS is meant to be restricted to our own frontend.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.cors")
public record CorsProperties(@NotBlank(message = "FRONTEND_ORIGIN must be set") String allowedOrigin) {

    public CorsProperties {
        if (allowedOrigin != null) {
            // Browsers send the Origin header without a trailing slash, so "http://x/" would never match.
            allowedOrigin = allowedOrigin.trim().replaceAll("/+$", "");
            if (allowedOrigin.equals("*")) {
                throw new IllegalArgumentException("FRONTEND_ORIGIN must be a specific origin, not '*'");
            }
        }
    }
}
