package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Redis stream configuration for job publishing and worker consuming.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.stream")
public record StreamProperties(
        @NotBlank String jobStream,
        @Min(1) long maxLen) {

    public StreamProperties {
        if (jobStream == null || jobStream.isBlank()) {
            jobStream = "eval.jobs";
        }
        if (maxLen <= 0) {
            maxLen = 10000;
        }
    }
}
