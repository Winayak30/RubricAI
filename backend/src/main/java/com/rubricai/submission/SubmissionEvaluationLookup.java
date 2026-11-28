package com.rubricai.submission;

import com.rubricai.submission.dto.SubmissionEvaluationView;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Seam allowing {@code submission} read endpoints to include student-safe evaluation summaries
 * implemented in {@code evaluation} without creating a package cycle.
 */
public interface SubmissionEvaluationLookup {

    Optional<SubmissionEvaluationView> findForSubmission(UUID submissionId);

    Map<UUID, SubmissionEvaluationView> findForSubmissions(Collection<UUID> submissionIds);
}
