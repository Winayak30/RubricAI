package com.rubricai.evaluation.review.dto;

import com.rubricai.evaluation.AuditAction;
import com.rubricai.evaluation.EvaluationStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EvaluationDetailResponse(
        UUID id,
        UUID submissionId,
        UUID examId,
        String examTitle,
        UUID questionId,
        String questionText,
        String modelAnswer,
        String studentEmail,
        String answerText,
        EvaluationStatus status,
        boolean injectionFlag,
        long version,
        BigDecimal totalAiScore,
        BigDecimal totalFinalScore,
        BigDecimal maxMarks,
        SignalsView signals,
        List<String> reasons,
        List<CriterionDetail> criteria,
        List<AuditEntry> auditHistory,
        UUID reviewedBy,
        Instant reviewedAt,
        String reviewComment,
        Instant createdAt,
        Instant updatedAt) {

    public record SignalsView(
            BigDecimal semanticSim,
            BigDecimal keywordCov,
            BigDecimal llmRatio,
            BigDecimal expectedRatio,
            BigDecimal gap,
            BigDecimal llmSelfConfidence,
            BigDecimal confidence,
            double confidenceThreshold,
            double gapThreshold) {
    }

    public record CriterionDetail(
            UUID criterionId,
            String description,
            BigDecimal maxMarks,
            BigDecimal aiScore,
            BigDecimal finalScore,
            String justification,
            String evidence) {
    }

    public record AuditEntry(
            UUID id,
            UUID criterionId,
            UUID teacherId,
            AuditAction action,
            BigDecimal oldFinalScore,
            BigDecimal newFinalScore,
            String reason,
            Instant createdAt) {
    }
}
