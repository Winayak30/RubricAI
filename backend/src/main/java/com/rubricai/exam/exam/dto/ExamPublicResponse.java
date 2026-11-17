package com.rubricai.exam.exam.dto;

import com.rubricai.exam.exam.Exam;
import java.util.UUID;

/** What a student sees: no owner, no timestamps. */
public record ExamPublicResponse(UUID id, String title) implements ExamView {

    public static ExamPublicResponse from(Exam exam) {
        return new ExamPublicResponse(exam.getId(), exam.getTitle());
    }
}
