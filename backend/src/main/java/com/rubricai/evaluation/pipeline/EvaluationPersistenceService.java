package com.rubricai.evaluation.pipeline;

import com.rubricai.evaluation.CriterionScore;
import com.rubricai.evaluation.CriterionScoreRepository;
import com.rubricai.evaluation.Evaluation;
import com.rubricai.evaluation.EvaluationRepository;
import com.rubricai.evaluation.pipeline.LlmResponseValidator.ValidatedCriterion;
import com.rubricai.evaluation.scoring.HybridScorer.ScoringOutcome;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.submission.SubmissionStatusService;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Separate persistence bean so {@link EvaluationService} never holds a database connection across
 * slow LLM and embedding calls, while committing the evaluation, criterion scores, injection flag,
 * optional on-demand question embedding, and {@code DONE} status atomically in one transaction.
 */
@Service
public class EvaluationPersistenceService {

    private final EvaluationRepository evaluations;
    private final CriterionScoreRepository criterionScores;
    private final QuestionRepository questions;
    private final SubmissionStatusService submissionStatusService;
    private final Clock clock;

    public EvaluationPersistenceService(EvaluationRepository evaluations,
                                        CriterionScoreRepository criterionScores,
                                        QuestionRepository questions,
                                        SubmissionStatusService submissionStatusService,
                                        Clock clock) {
        this.evaluations = evaluations;
        this.criterionScores = criterionScores;
        this.questions = questions;
        this.submissionStatusService = submissionStatusService;
        this.clock = clock;
    }

    @Transactional
    public void persist(UUID submissionId,
                        UUID questionId,
                        ScoringOutcome outcome,
                        List<ValidatedCriterion> criteria,
                        boolean injectionFlag,
                        float[] computedModelEmbeddingIfMissing) {
        Evaluation savedEvaluation = evaluations.saveAndFlush(new Evaluation(
                submissionId,
                outcome.totalAiScore(),
                outcome.confidence(),
                outcome.status(),
                outcome.llmRatio(),
                outcome.semanticSim(),
                outcome.keywordCov(),
                outcome.llmSelfConfidence(),
                outcome.gap(),
                clock.instant()));

        List<CriterionScore> scoreRows = criteria.stream()
                .map(c -> new CriterionScore(
                        savedEvaluation.getId(),
                        c.criterionId(),
                        c.score(),
                        c.justification(),
                        c.evidence()))
                .toList();
        criterionScores.saveAll(scoreRows);

        if (injectionFlag) {
            submissionStatusService.markInjectionFlagged(submissionId);
        }

        if (computedModelEmbeddingIfMissing != null) {
            questions.findById(questionId).ifPresent(q -> {
                if (q.getModelEmbedding() == null) {
                    q.setModelEmbedding(computedModelEmbeddingIfMissing);
                    questions.save(q);
                }
            });
        }

        submissionStatusService.markDone(submissionId);
    }
}
