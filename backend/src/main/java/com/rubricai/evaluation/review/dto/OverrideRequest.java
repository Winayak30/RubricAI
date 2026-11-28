package com.rubricai.evaluation.review.dto;

import com.rubricai.common.validation.HalfStep;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record OverrideRequest(
        @NotNull(message = "version is required") Long version,
        @Size(max = 1000, message = "comment must not exceed 1000 characters") String comment,
        @Valid List<CriterionOverride> criteria) {

    public record CriterionOverride(
            @NotNull(message = "criterionId is required") UUID criterionId,
            @NotNull(message = "finalScore is required")
            @DecimalMin(value = "0.0", message = "finalScore must be >= 0")
            @HalfStep BigDecimal finalScore,
            @Size(max = 500, message = "reason must not exceed 500 characters") String reason) {
    }
}
