package com.rubricai.evaluation.pipeline;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubricai.common.config.InjectionProperties;
import com.rubricai.common.config.ScoringProperties;
import com.rubricai.common.error.NotFoundException;
import com.rubricai.common.error.UnprocessableEntityException;
import com.rubricai.evaluation.EvaluationRepository;
import com.rubricai.evaluation.scoring.HybridScorer;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.exam.rubric.RubricCriterionRepository;
import com.rubricai.llm.EmbeddingClient;
import com.rubricai.llm.LlmClient;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.LlmResult;
import com.rubricai.llm.TransientLlmException;
import com.rubricai.submission.SubmissionStatus;
import com.rubricai.submission.SubmissionStatusService;
import com.rubricai.submission.SubmissionWorkItem;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class EvaluationServiceUnitTest {

    private EvaluationRepository evaluations;
    private SubmissionStatusService submissionStatusService;
    private QuestionRepository questions;
    private RubricCriterionRepository criteriaRepo;
    private LlmClient llmClient;
    private EmbeddingClient embeddingClient;
    private EvaluationPersistenceService persistenceService;
    private EvaluationService service;

    private UUID submissionId;
    private UUID questionId;
    private UUID criterionId;
    private Question question;
    private RubricCriterion criterion;

    @BeforeEach
    void setup() throws Exception {
        evaluations = mock(EvaluationRepository.class);
        submissionStatusService = mock(SubmissionStatusService.class);
        questions = mock(QuestionRepository.class);
        criteriaRepo = mock(RubricCriterionRepository.class);
        llmClient = mock(LlmClient.class);
        embeddingClient = mock(EmbeddingClient.class);
        persistenceService = mock(EvaluationPersistenceService.class);

        InjectionDetector detector = new InjectionDetector(new InjectionProperties(List.of("ignore previous instructions")));
        PromptBuilder promptBuilder = new PromptBuilder();
        LlmResponseValidator validator = new LlmResponseValidator(new ObjectMapper());
        HybridScorer scorer = new HybridScorer(new ScoringProperties(0.65, 0.35, "semantic=0.67,keyword=0.33"));

        service = new EvaluationService(
                evaluations, submissionStatusService, questions, criteriaRepo,
                detector, promptBuilder, llmClient, embeddingClient, validator, scorer, persistenceService);

        submissionId = UUID.randomUUID();
        questionId = UUID.randomUUID();
        criterionId = UUID.randomUUID();

        question = new Question(UUID.randomUUID(), "Explain gravity.", "Mass attracts mass.",
                List.of("mass"), new BigDecimal("10.0"), new float[]{1f, 0f}, 1, Instant.now());
        setId(question, questionId);

        criterion = new RubricCriterion(questionId, "Mentions mass", new BigDecimal("10.0"), 1, Instant.now());
        setId(criterion, criterionId);

        when(evaluations.existsBySubmissionId(submissionId)).thenReturn(false);
        when(submissionStatusService.findWorkItem(submissionId))
                .thenReturn(Optional.of(new SubmissionWorkItem(submissionId, questionId, "Mass attracts other mass.", SubmissionStatus.PROCESSING)));
        when(questions.findById(questionId)).thenReturn(Optional.of(question));
        when(criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(questionId)).thenReturn(List.of(criterion));
        when(embeddingClient.embed(any())).thenReturn(new float[]{1f, 0f});
    }

    @Test
    void repairRetrySucceedsOnSecondCallAfterInitialInvalidJson() {
        String validJson = """
                {"criteria":[{"criterionId":"%s","score":8.0,"justification":"Mentions mass.","evidence":"Mass attracts other mass."}],"confidence":0.9}
                """.formatted(criterionId);
        when(llmClient.evaluate(any(LlmRequest.class)))
                .thenReturn(new LlmResult("not-json"))
                .thenReturn(new LlmResult(validJson));

        service.evaluate(submissionId);

        verify(llmClient, times(2)).evaluate(any(LlmRequest.class));
        verify(persistenceService).persist(eq(submissionId), eq(questionId), any(), anyList(), eq(false), eq(null));
    }

    @Test
    void persistentHardFailureAfterRepairRetryThrowsFixedTransientException() {
        when(llmClient.evaluate(any(LlmRequest.class)))
                .thenReturn(new LlmResult("bad-1"))
                .thenReturn(new LlmResult("bad-2"));

        assertThatThrownBy(() -> service.evaluate(submissionId))
                .isInstanceOf(TransientLlmException.class)
                .hasMessage("LLM response failed schema validation after repair retry");

        verify(llmClient, times(2)).evaluate(any(LlmRequest.class));
        verify(persistenceService, never()).persist(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void dataIntegrityViolationOnDuplicateEvaluationReturnsNormally() {
        String validJson = """
                {"criteria":[{"criterionId":"%s","score":8.0,"justification":"Mentions mass.","evidence":"Mass attracts other mass."}],"confidence":0.9}
                """.formatted(criterionId);
        when(llmClient.evaluate(any(LlmRequest.class))).thenReturn(new LlmResult(validJson));
        doThrow(new DataIntegrityViolationException("uk_evaluations_submission"))
                .when(persistenceService).persist(any(), any(), any(), any(), anyBoolean(), any());
        when(evaluations.existsBySubmissionId(submissionId)).thenReturn(false, true);

        assertThatCode(() -> service.evaluate(submissionId)).doesNotThrowAnyException();
    }

    @Test
    void missingSubmissionOrIncompleteRubricThrowsPermanentExceptions() {
        UUID missingId = UUID.randomUUID();
        when(evaluations.existsBySubmissionId(missingId)).thenReturn(false);
        when(submissionStatusService.findWorkItem(missingId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.evaluate(missingId)).isInstanceOf(NotFoundException.class);

        // Incomplete rubric
        RubricCriterion partial = new RubricCriterion(questionId, "Partial", new BigDecimal("5.0"), 1, Instant.now());
        when(criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(questionId)).thenReturn(List.of(partial));
        assertThatThrownBy(() -> service.evaluate(submissionId)).isInstanceOf(UnprocessableEntityException.class);
    }

    private static void setId(Object target, UUID id) throws Exception {
        Field f = target.getClass().getDeclaredField("id");
        f.setAccessible(true);
        f.set(target, id);
    }
}
