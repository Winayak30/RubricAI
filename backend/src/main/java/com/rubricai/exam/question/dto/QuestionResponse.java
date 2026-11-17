package com.rubricai.exam.question.dto;

import com.rubricai.exam.question.Question;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Teacher view. {@code rubricComplete} and {@code rubricMarksTotal} tell the teacher whether the criteria
 * add up to {@code maxMarks} (ST-4 refuses submissions with 422 until they do). There is no embedding field:
 * the vector never leaves the database layer.
 */
public record QuestionResponse(
        UUID id,
        UUID examId,
        String text,
        String modelAnswer,
        List<String> keywords,
        BigDecimal maxMarks,
        int position,
        boolean rubricComplete,
        BigDecimal rubricMarksTotal,
        Instant createdAt,
        Instant updatedAt) implements QuestionView {

    public static QuestionResponse from(Question q, boolean rubricComplete, BigDecimal rubricMarksTotal) {
        return new QuestionResponse(q.getId(), q.getExamId(), q.getText(), q.getModelAnswer(), q.getKeywords(),
                q.getMaxMarks(), q.getPosition(), rubricComplete, rubricMarksTotal, q.getCreatedAt(), q.getUpdatedAt());
    }
}
