package com.rubricai.submission.dto;

import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Public response for student submissions. Deliberately excludes internal fields such as
 * {@code idempotencyKey}, {@code failureReason}, and evaluation internals (ST-6 adds evaluation summary).
 */
public record SubmissionResponse(
        UUID id,
        UUID questionId,
        SubmissionStatus status,
        Instant createdAt,
        Instant updatedAt) {

    public static SubmissionResponse from(Submission submission) {
        return new SubmissionResponse(
                submission.getId(),
                submission.getQuestionId(),
                submission.getStatus(),
                submission.getCreatedAt(),
                submission.getUpdatedAt());
    }
}
