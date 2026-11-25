package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Submission constraints, including the maximum character length of a student's answer text.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.submission")
public record SubmissionProperties(
        @Min(value = 1, message = "maxAnswerLength must be at least 1") int maxAnswerLength) {

    public SubmissionProperties {
        if (maxAnswerLength <= 0) {
            maxAnswerLength = 10000;
        }
    }
}
