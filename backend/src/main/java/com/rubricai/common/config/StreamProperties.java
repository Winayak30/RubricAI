package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Redis stream configuration for job publishing, worker consumption, and dead-lettering.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.stream")
public record StreamProperties(
        @NotBlank(message = "JOB_STREAM must not be blank") String jobStream,
        @NotBlank(message = "DLQ_STREAM must not be blank") String dlqStream,
        @NotBlank(message = "CONSUMER_GROUP must not be blank") String consumerGroup,
        @Min(value = 1, message = "maxLen must be at least 1") long maxLen,
        @Min(value = 1, message = "dlqMaxLen must be at least 1") long dlqMaxLen) {
}
