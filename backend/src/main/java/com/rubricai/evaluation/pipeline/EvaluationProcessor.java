package com.rubricai.evaluation.pipeline;

import java.util.UUID;

/**
 * Evaluates a single student submission against its question's rubric and persists the result.
 *
 * <p>ST-5 provides a temporary {@link PlaceholderEvaluationProcessor}; ST-6 replaces it with the real
 * evaluation pipeline and hybrid scoring implementation.
 */
public interface EvaluationProcessor {

    void process(UUID submissionId);
}
