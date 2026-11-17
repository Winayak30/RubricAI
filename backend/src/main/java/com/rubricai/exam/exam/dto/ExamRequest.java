package com.rubricai.exam.exam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ExamRequest(
        @NotBlank @Size(max = ExamRequest.TITLE_MAX) String title) {

    public static final int TITLE_MAX = 200;
}
