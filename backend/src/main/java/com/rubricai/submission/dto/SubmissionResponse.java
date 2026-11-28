package com.rubricai.submission.dto;

import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Public response for student submissions. Deliberately excludes internal fields such as
 * {@code idempotencyKey}, {@code failureReason}, {@code answerText}, and answer-key / signal internals.
 */
public record SubmissionResponse(
        UUID id,
        UUID questionId,
        String answerText,
        SubmissionStatus status,
        Instant createdAt,
        Instant updatedAt,
        SubmissionEvaluationView evaluation) {

    public static SubmissionResponse from(Submission submission) {
        return from(submission, null);
    }

    public static SubmissionResponse from(Submission submission, SubmissionEvaluationView evaluation) {
        return new SubmissionResponse(
                submission.getId(),
                submission.getQuestionId(),
                submission.getAnswerText(),
                submission.getStatus(),
                submission.getCreatedAt(),
                submission.getUpdatedAt(),
                evaluation);
    }
}
