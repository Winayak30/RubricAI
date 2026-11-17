package com.rubricai.exam;

import java.util.UUID;
import org.springframework.stereotype.Component;

/** Placeholder until ST-4 adds submissions: nothing is ever locked. ST-4 removes this class. */
@Component
public class DefaultQuestionSubmissionGuard implements QuestionSubmissionGuard {

    @Override
    public boolean hasSubmissions(UUID questionId) {
        return false;
    }

    @Override
    public boolean hasSubmissionsForExam(UUID examId) {
        return false;
    }
}
