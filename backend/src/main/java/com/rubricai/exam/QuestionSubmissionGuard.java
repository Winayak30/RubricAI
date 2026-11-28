package com.rubricai.exam;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Answers "has anyone answered this yet?" so exam content can be locked once students have submitted.
 *
 * <p>Used for: delete exam (409), delete question (409), create/update/delete criterion (409), and
 * update question when its text or marks change (409).
 */
public interface QuestionSubmissionGuard {

    boolean hasSubmissions(UUID questionId);

    boolean hasSubmissionsForExam(UUID examId);

    default Map<UUID, Long> countSubmissionsByExam(Collection<UUID> examIds) {
        return Map.of();
    }
}
