package com.rubricai.evaluation.review.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReviewQueueItem(
        UUID evaluationId,
        UUID submissionId,
        UUID examId,
        String examTitle,
        UUID questionId,
        String questionText,
        String studentEmail,
        BigDecimal totalAiScore,
        BigDecimal totalFinalScore,
        BigDecimal maxMarks,
        BigDecimal confidence,
        BigDecimal gap,
        boolean injectionFlag,
        List<String> reasons,
        Instant createdAt) {
}
