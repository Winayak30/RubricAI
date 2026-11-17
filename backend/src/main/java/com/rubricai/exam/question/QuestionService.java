package com.rubricai.exam.question;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.auth.user.Role;
import com.rubricai.common.error.ConflictException;
import com.rubricai.common.error.InvalidRequestException;
import com.rubricai.common.web.PageRequests;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.ExamAccess;
import com.rubricai.exam.Marks;
import com.rubricai.exam.QuestionSubmissionGuard;
import com.rubricai.exam.exam.Exam;
import com.rubricai.exam.exam.ExamRepository;
import com.rubricai.exam.question.dto.QuestionPublicResponse;
import com.rubricai.exam.question.dto.QuestionRequest;
import com.rubricai.exam.question.dto.QuestionResponse;
import com.rubricai.exam.question.dto.QuestionView;
import com.rubricai.exam.rubric.RubricCriterionRepository;
import com.rubricai.exam.rubric.RubricService;
import com.rubricai.llm.EmbeddingClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Questions of an exam.
 *
 * <p><b>Embedding.</b> {@code model_embedding} is computed from the model answer on create, and on update
 * only when the model answer actually changed. The call to the embedding provider is a slow network call,
 * so it is made <em>before</em> the transaction starts: no database connection and no row lock is held
 * while waiting for it. If the call fails the question is still saved with a {@code null} embedding and
 * the worker computes it on demand later (ST-6). The warning log never contains the question or answer.
 *
 * <p>Methods are not {@code @Transactional} themselves for that reason; each opens its own short
 * transaction with a {@link TransactionTemplate}.
 */
@Service
public class QuestionService {

    private static final Logger log = LoggerFactory.getLogger(QuestionService.class);
    private static final Sort BY_POSITION = Sort.by(Sort.Order.asc("position"), Sort.Order.asc("id"));

    private final QuestionRepository questions;
    private final ExamRepository exams;
    private final RubricCriterionRepository criteria;
    private final RubricService rubric;
    private final ExamAccess access;
    private final QuestionSubmissionGuard guard;
    private final EmbeddingClient embeddings;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readOnlyTx;

    public QuestionService(QuestionRepository questions, ExamRepository exams, RubricCriterionRepository criteria,
                           RubricService rubric, ExamAccess access, QuestionSubmissionGuard guard,
                           EmbeddingClient embeddings, Clock clock, PlatformTransactionManager txManager) {
        this.questions = questions;
        this.exams = exams;
        this.criteria = criteria;
        this.rubric = rubric;
        this.access = access;
        this.guard = guard;
        this.embeddings = embeddings;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
    }

    // ---- reads ------------------------------------------------------------------------------------------

    /** The owning teacher gets the full DTO; any student gets the public one (id, text, maxMarks). */
    public PageResponse<QuestionView> listForExam(UUID examId, AuthenticatedUser caller, Pageable requested) {
        return readOnlyTx.execute(status -> {
            Pageable pageable = PageRequests.of(requested, BY_POSITION);
            if (caller.role() == Role.TEACHER) {
                access.requireOwnedExam(examId, caller);
                Page<Question> page = questions.findByExamId(examId, pageable);
                Map<UUID, BigDecimal> totals = rubric.marksTotals(page.map(Question::getId).getContent());
                return PageResponse.from(page, q -> teacherView(q, totals.get(q.getId())));
            }
            exams.findById(examId).orElseThrow(() -> Ownership.notFound("Exam"));
            return PageResponse.from(questions.findByExamId(examId, pageable), QuestionPublicResponse::from);
        });
    }

    public QuestionView get(UUID questionId, AuthenticatedUser caller) {
        return readOnlyTx.execute(status -> {
            if (caller.role() == Role.TEACHER) {
                Question q = access.requireOwnedQuestion(questionId, caller);
                return teacherView(q, rubric.marksTotal(questionId));
            }
            return QuestionPublicResponse.from(
                    questions.findById(questionId).orElseThrow(() -> Ownership.notFound("Question")));
        });
    }

    // ---- writes -----------------------------------------------------------------------------------------

    public QuestionResponse create(UUID examId, QuestionRequest request, AuthenticatedUser caller) {
        access.requireOwnedExam(examId, caller); // 404 before spending an embedding call on a stranger's exam
        List<String> keywords = Keywords.normalize(request.keywords());
        float[] embedding = embedOrNull(request.modelAnswer());

        return tx.execute(status -> {
            // Locking the exam row serialises concurrent creates, so two questions cannot get the same position.
            Exam exam = exams.lockById(examId).orElseThrow(() -> Ownership.notFound("Exam"));
            Ownership.requireOwner(exam.getTeacherId(), caller, "Exam");
            int position = questions.maxPosition(examId) + 1;
            Question question = questions.save(new Question(examId, request.text(), request.modelAnswer(), keywords,
                    Marks.normalize(request.maxMarks()), embedding, position, clock.instant()));
            return teacherView(question, rubric.marksTotal(question.getId()));
        });
    }

    public QuestionResponse update(UUID questionId, QuestionRequest request, AuthenticatedUser caller) {
        List<String> keywords = Keywords.normalize(request.keywords());

        // Unlocked pre-read, only to decide whether an embedding call is needed. The decision is re-checked
        // under the row lock below, so a concurrent edit cannot make it wrong.
        Question current = access.requireOwnedQuestion(questionId, caller);
        boolean answerChanged = !current.getModelAnswer().equals(request.modelAnswer());
        float[] embedding = answerChanged ? embedOrNull(request.modelAnswer()) : null;

        return tx.execute(status -> {
            Question question = access.requireOwnedQuestionLocked(questionId, caller);
            BigDecimal newMarks = Marks.normalize(request.maxMarks());

            BigDecimal largestCriterion = criteria.largestMarks(questionId);
            if (largestCriterion != null && newMarks.compareTo(largestCriterion) < 0) {
                throw new InvalidRequestException("maxMarks",
                        "must not be lower than the largest rubric criterion (" + largestCriterion.toPlainString() + ")");
            }

            boolean textChanged = !question.getText().equals(request.text());
            boolean marksChanged = question.getMaxMarks().compareTo(newMarks) != 0;
            if ((textChanged || marksChanged) && guard.hasSubmissions(questionId)) {
                throw new ConflictException(
                        "The question has submissions, so its text and marks can no longer be changed");
            }

            boolean answerChangedNow = !question.getModelAnswer().equals(request.modelAnswer());
            question.edit(request.text(), request.modelAnswer(), keywords, newMarks, clock.instant());
            if (answerChangedNow) {
                // If the pre-read saw no change but the answer changed meanwhile (rare race), embed here instead.
                question.setModelEmbedding(answerChanged ? embedding : embedOrNull(request.modelAnswer()));
            }
            Question saved = questions.save(question);
            return teacherView(saved, rubric.marksTotal(questionId));
        });
    }

    public void delete(UUID questionId, AuthenticatedUser caller) {
        tx.executeWithoutResult(status -> {
            Question question = access.requireOwnedQuestionLocked(questionId, caller);
            if (guard.hasSubmissions(questionId)) {
                throw new ConflictException("The question has submissions and cannot be deleted");
            }
            questions.delete(question); // criteria go with it: ON DELETE CASCADE
        });
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private QuestionResponse teacherView(Question q, BigDecimal criteriaTotal) {
        BigDecimal total = criteriaTotal == null ? Marks.normalize(BigDecimal.ZERO) : criteriaTotal;
        return QuestionResponse.from(q, RubricService.isComplete(q.getMaxMarks(), total), total);
    }

    /**
     * Embeds the model answer, or returns {@code null} when the provider fails. Any failure counts (a transient
     * outage, a permanent configuration error, an unexpected exception): the teacher's work must be saved either
     * way. Only the exception class is logged. The message could echo provider output, and the text itself is
     * private (answer key).
     */
    private float[] embedOrNull(String modelAnswer) {
        try {
            return embeddings.embed(modelAnswer);
        } catch (RuntimeException e) {
            log.warn("Model-answer embedding failed ({}); saving the question without it, the worker will compute it later",
                    e.getClass().getSimpleName());
            return null;
        }
    }
}
