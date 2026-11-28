package com.rubricai.evaluation.pipeline;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Temporary ST-5 placeholder {@link EvaluationProcessor} until ST-6 implements the real LLM evaluation
 * and hybrid scoring pipeline.
 *
 * <p>Performs no scoring and returns normally so consumed jobs transition to {@code DONE}.
 */
@Service
public class PlaceholderEvaluationProcessor implements EvaluationProcessor {

    private static final Logger log = LoggerFactory.getLogger(PlaceholderEvaluationProcessor.class);

    @Override
    public void process(UUID submissionId) {
        log.info("Evaluation pipeline not implemented yet (temporary ST-5 placeholder); completing submission {} without scoring",
                submissionId);
    }
}
