package com.rubricai.evaluation.pipeline;

import com.rubricai.common.error.NotFoundException;
import com.rubricai.common.error.UnprocessableEntityException;
import com.rubricai.evaluation.EvaluationRepository;
import com.rubricai.evaluation.pipeline.LlmResponseValidator.ValidatedResponse;
import com.rubricai.evaluation.pipeline.LlmResponseValidator.ValidationResult;
import com.rubricai.evaluation.scoring.CosineSimilarity;
import com.rubricai.evaluation.scoring.HybridScorer;
import com.rubricai.evaluation.scoring.HybridScorer.CriterionInput;
import com.rubricai.evaluation.scoring.HybridScorer.ScoringOutcome;
import com.rubricai.evaluation.scoring.KeywordMatcher;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.exam.rubric.RubricCriterionRepository;
import com.rubricai.exam.rubric.RubricService;
import com.rubricai.llm.EmbeddingClient;
import com.rubricai.llm.LlmClient;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.LlmResult;
import com.rubricai.llm.TransientLlmException;
import com.rubricai.submission.SubmissionStatusService;
import com.rubricai.submission.SubmissionWorkItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Orchestrates the ST-6 evaluation pipeline for a single submission.
 *
 * <p>Deliberately NOT {@code @Transactional}: embedding and LLM calls run outside any database
 * transaction so Hikari connections are never held across network I/O. Persistence is delegated to
 * {@link EvaluationPersistenceService} in a single atomic transaction.
 */
@Service
public class EvaluationService implements EvaluationProcessor {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);

    private final EvaluationRepository evaluations;
    private final SubmissionStatusService submissionStatusService;
    private final QuestionRepository questions;
    private final RubricCriterionRepository criteriaRepo;
    private final InjectionDetector injectionDetector;
    private final PromptBuilder promptBuilder;
    private final LlmClient llmClient;
    private final EmbeddingClient embeddingClient;
    private final LlmResponseValidator validator;
    private final HybridScorer hybridScorer;
    private final EvaluationPersistenceService persistenceService;

    public EvaluationService(EvaluationRepository evaluations,
                             SubmissionStatusService submissionStatusService,
                             QuestionRepository questions,
                             RubricCriterionRepository criteriaRepo,
                             InjectionDetector injectionDetector,
                             PromptBuilder promptBuilder,
                             LlmClient llmClient,
                             EmbeddingClient embeddingClient,
                             LlmResponseValidator validator,
                             HybridScorer hybridScorer,
                             EvaluationPersistenceService persistenceService) {
        this.evaluations = evaluations;
        this.submissionStatusService = submissionStatusService;
        this.questions = questions;
        this.criteriaRepo = criteriaRepo;
        this.injectionDetector = injectionDetector;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
        this.embeddingClient = embeddingClient;
        this.validator = validator;
        this.hybridScorer = hybridScorer;
        this.persistenceService = persistenceService;
    }

    @Override
    public void process(UUID submissionId) {
        evaluate(submissionId);
    }

    public void evaluate(UUID submissionId) {
        // Idempotency fast-path: skip LLM/embedding work if already evaluated.
        if (evaluations.existsBySubmissionId(submissionId)) {
            log.debug("Evaluation already exists for submission {}; skipping", submissionId);
            return;
        }

        SubmissionWorkItem workItem = submissionStatusService.findWorkItem(submissionId)
                .orElseThrow(() -> new NotFoundException("Submission not found"));

        Question question = questions.findById(workItem.questionId())
                .orElseThrow(() -> new NotFoundException("Question not found"));

        List<RubricCriterion> criteria = criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(question.getId());
        BigDecimal criteriaSum = criteria.stream()
                .map(RubricCriterion::getMaxMarks)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (criteria.isEmpty() || !RubricService.isComplete(question.getMaxMarks(), criteriaSum)) {
            throw new UnprocessableEntityException("The rubric for this question is incomplete");
        }

        boolean injectionFlag = injectionDetector.isSuspected(workItem.answerText());
        if (injectionFlag) {
            log.warn("Prompt-injection heuristic flagged submission {}", submissionId);
        }

        // Compute embeddings outside any DB transaction.
        float[] answerEmbedding = embeddingClient.embed(workItem.answerText());
        float[] modelEmbedding = question.getModelEmbedding();
        float[] computedModelEmbedding = null;
        if (modelEmbedding == null) {
            computedModelEmbedding = embeddingClient.embed(question.getModelAnswer());
            modelEmbedding = computedModelEmbedding;
        }
        double semanticSim = CosineSimilarity.cosine(answerEmbedding, modelEmbedding);
        BigDecimal keywordCov = KeywordMatcher.coverage(workItem.answerText(), question.getKeywords()).orElse(null);

        // Call LLM + validate with at most 1 in-pipeline repair retry.
        LlmRequest initialRequest = promptBuilder.build(question, criteria, workItem.answerText());
        LlmResult initialResult = llmClient.evaluate(initialRequest);
        ValidationResult validation = validator.validate(initialResult, workItem.answerText(), criteria);

        if (!validation.isFullyValid()) {
            log.warn("LLM response for submission {} failed validation ({} hard, {} evidence); issuing repair retry",
                    submissionId, validation.hardErrors().size(), validation.evidenceErrors().size());
            LlmRequest repairRequest = promptBuilder.buildRepair(initialRequest, validation.allErrors());
            LlmResult repairResult = llmClient.evaluate(repairRequest);
            validation = validator.validate(repairResult, workItem.answerText(), criteria);
        }

        if (validation.hasHardErrors()) {
            // Fixed message only: never log raw LLM output or answer text.
            throw new TransientLlmException("LLM response failed schema validation after repair retry");
        }

        ValidatedResponse validated = validation.response();
        List<CriterionInput> scoreInputs = validated.criteria().stream()
                .map(c -> new CriterionInput(c.criterionId(), c.score(), c.justification(), c.evidence()))
                .toList();

        ScoringOutcome outcome = hybridScorer.score(
                scoreInputs,
                question.getMaxMarks(),
                validated.confidence(),
                semanticSim,
                keywordCov,
                injectionFlag,
                validated.unverifiedCriteriaCount());

        try {
            persistenceService.persist(
                    submissionId,
                    question.getId(),
                    outcome,
                    validated.criteria(),
                    injectionFlag,
                    computedModelEmbedding);
        } catch (DataIntegrityViolationException ex) {
            // Race on uk_evaluations_submission: another delivery already persisted the evaluation.
            if (evaluations.existsBySubmissionId(submissionId)) {
                log.debug("Duplicate evaluation detected for submission {}; ignoring race", submissionId);
                return;
            }
            throw ex;
        }
    }
}
