package com.rubricai.common.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Evaluation scoring configuration (CONFIDENCE_THRESHOLD, GAP_THRESHOLD, SIGNAL_WEIGHTS).
 * Bad values fail startup. The scoring logic that uses them arrives in ST-6.
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.scoring")
public record ScoringProperties(
        @DecimalMin(value = "0.0", message = "CONFIDENCE_THRESHOLD must be between 0 and 1")
        @DecimalMax(value = "1.0", message = "CONFIDENCE_THRESHOLD must be between 0 and 1")
        double confidenceThreshold,
        @DecimalMin(value = "0.0", message = "GAP_THRESHOLD must be between 0 and 1")
        @DecimalMax(value = "1.0", message = "GAP_THRESHOLD must be between 0 and 1")
        double gapThreshold,
        @NotBlank(message = "SIGNAL_WEIGHTS must be set")
        String signalWeights) {

    public ScoringProperties {
        // Parse eagerly so a malformed SIGNAL_WEIGHTS fails at startup, not on the first submission.
        if (signalWeights != null && !signalWeights.isBlank()) {
            SignalWeights.parse(signalWeights);
        }
    }

    public SignalWeights weights() {
        return SignalWeights.parse(signalWeights);
    }
}
