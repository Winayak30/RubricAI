package com.rubricai.exam.rubric.dto;

import com.rubricai.exam.rubric.RubricCriterion;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Teacher-only: criteria are never shown to students. */
public record CriterionResponse(
        UUID id,
        UUID questionId,
        String description,
        BigDecimal maxMarks,
        int position,
        Instant createdAt,
        Instant updatedAt) {

    public static CriterionResponse from(RubricCriterion c) {
        return new CriterionResponse(c.getId(), c.getQuestionId(), c.getDescription(), c.getMaxMarks(),
                c.getPosition(), c.getCreatedAt(), c.getUpdatedAt());
    }
}
