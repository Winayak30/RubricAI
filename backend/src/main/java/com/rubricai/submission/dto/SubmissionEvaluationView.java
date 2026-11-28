package com.rubricai.submission.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Student-facing summary of an evaluation attached to {@link SubmissionResponse}.
 *
 * <p>When {@code status} is {@code NEEDS_REVIEW}, {@code totalFinalScore}, {@code maxMarks}, and
 * {@code criteria} are {@code null} (all scores hidden pending teacher review). Never exposes
 * {@code modelAnswer}, {@code keywords}, embeddings, or internal scoring signals.
 */
public record SubmissionEvaluationView(
        String status,
        BigDecimal totalFinalScore,
        BigDecimal maxMarks,
        List<CriterionSummary> criteria) {

    public SubmissionEvaluationView {
        criteria = criteria == null ? null : List.copyOf(criteria);
    }

    public static SubmissionEvaluationView pendingReview() {
        return new SubmissionEvaluationView("NEEDS_REVIEW", null, null, null);
    }

    public record CriterionSummary(
            UUID criterionId,
            String description,
            BigDecimal maxMarks,
            BigDecimal finalScore,
            String justification,
            String evidence) {
    }
}
