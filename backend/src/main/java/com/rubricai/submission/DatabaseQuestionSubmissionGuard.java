package com.rubricai.submission;

import com.rubricai.exam.QuestionSubmissionGuard;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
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

    @Override
    public Map<UUID, Long> countSubmissionsByExam(Collection<UUID> examIds) {
        Map<UUID, Long> counts = new HashMap<>();
        if (examIds == null || examIds.isEmpty()) {
            return counts;
        }
        for (SubmissionRepository.ExamSubmissionCount row : submissions.countByExamIds(examIds)) {
            counts.put(row.getExamId(), row.getTotal());
        }
        return counts;
    }
}
