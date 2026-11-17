package com.rubricai.exam.exam.dto;

import com.rubricai.exam.exam.Exam;
import java.time.Instant;
import java.util.UUID;

/** What the owning teacher sees. */
public record ExamResponse(UUID id, String title, Instant createdAt, Instant updatedAt) implements ExamView {

    public static ExamResponse from(Exam exam) {
        return new ExamResponse(exam.getId(), exam.getTitle(), exam.getCreatedAt(), exam.getUpdatedAt());
    }
}
