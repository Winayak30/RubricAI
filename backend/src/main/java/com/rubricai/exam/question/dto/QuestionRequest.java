package com.rubricai.exam.question.dto;

import com.rubricai.common.validation.HalfStep;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * Create and update body (PUT replaces the whole question). {@code keywords} is normalised and
 * limit-checked by {@code Keywords.normalize} in the service; it is optional.
 */
public record QuestionRequest(
        @NotBlank @Size(max = QuestionRequest.TEXT_MAX) String text,
        @NotBlank @Size(max = QuestionRequest.MODEL_ANSWER_MAX) String modelAnswer,
        List<String> keywords,
        @NotNull @Positive @HalfStep @DecimalMax("1000") BigDecimal maxMarks) {

    public static final int TEXT_MAX = 5000;
    public static final int MODEL_ANSWER_MAX = 10000;
}
