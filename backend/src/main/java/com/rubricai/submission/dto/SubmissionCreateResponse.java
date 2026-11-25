package com.rubricai.submission.dto;

import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionStatus;
import java.util.UUID;

/**
 * Immediate response payload for a 202 Accepted submission.
 */
public record SubmissionCreateResponse(UUID id, SubmissionStatus status) {

    public static SubmissionCreateResponse from(Submission submission) {
        return new SubmissionCreateResponse(submission.getId(), submission.getStatus());
    }
}
