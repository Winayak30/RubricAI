package com.rubricai.submission.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record SubmissionRequest(
        @NotNull(message = "questionId is required") UUID questionId,
        @NotBlank(message = "answerText must not be blank") String answerText) {
}
