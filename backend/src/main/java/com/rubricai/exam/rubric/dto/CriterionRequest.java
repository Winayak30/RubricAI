package com.rubricai.exam.rubric.dto;

import com.rubricai.common.validation.HalfStep;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Create and update body. The "cannot exceed the question's marks" rule needs the question, so the service checks it. */
public record CriterionRequest(
        @NotBlank @Size(max = CriterionRequest.DESCRIPTION_MAX) String description,
        @NotNull @Positive @HalfStep @DecimalMax("1000") BigDecimal maxMarks) {

    public static final int DESCRIPTION_MAX = 1000;
}
