package com.rubricai.submission;

import com.rubricai.exam.QuestionSubmissionGuard;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Checks whether any submissions exist for a given question or exam.
 */
@Component
public class DatabaseQuestionSubmissionGuard implements QuestionSubmissionGuard {

    private final SubmissionRepository submissions;

    public DatabaseQuestionSubmissionGuard(SubmissionRepository submissions) {
        this.submissions = submissions;
    }

    @Override
    public boolean hasSubmissions(UUID questionId) {
        return submissions.existsByQuestionId(questionId);
    }

    @Override
    public boolean hasSubmissionsForExam(UUID examId) {
        return submissions.existsForExam(examId);
    }
}
