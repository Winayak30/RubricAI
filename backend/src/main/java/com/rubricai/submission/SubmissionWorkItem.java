package com.rubricai.submission;

import java.util.UUID;

/**
 * Read-only snapshot of a submission passed to the evaluation pipeline without exposing the JPA entity.
 * Overrides {@link #toString()} so student answer text never reaches logs.
 */
public record SubmissionWorkItem(UUID id, UUID questionId, String answerText, SubmissionStatus status) {

    @Override
    public String toString() {
        return "SubmissionWorkItem[id=" + id + ", questionId=" + questionId + ", status=" + status + "]";
    }
}
