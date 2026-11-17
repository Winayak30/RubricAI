package com.rubricai.exam.rubric;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.common.error.ConflictException;
import com.rubricai.common.error.InvalidRequestException;
import com.rubricai.common.web.PageRequests;
import com.rubricai.common.web.PageResponse;
import com.rubricai.exam.ExamAccess;
import com.rubricai.exam.Marks;
import com.rubricai.exam.QuestionSubmissionGuard;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.exam.rubric.RubricCriterionRepository.MarksTotal;
import com.rubricai.exam.rubric.dto.CriterionRequest;
import com.rubricai.exam.rubric.dto.CriterionResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rubric criteria of a question, and the rubric completeness rule.
 *
 * <p><b>Completeness rule.</b> A rubric is <em>complete</em> when {@code sum(criteria.maxMarks)} equals the
 * question's {@code maxMarks}. It is deliberately not enforced while a teacher adds criteria one by one
 * (the sum is only right after the last one). It is exposed by {@link #isComplete(UUID)} and in the teacher's
 * question response; ST-4 uses it to refuse submissions with 422.
 *
 * <p><b>Per-criterion rule.</b> One criterion can never be worth more than its question, and a question's
 * marks cannot be lowered below its largest criterion (see {@code QuestionService}).
 */
@Service
public class RubricService {

    private static final Sort BY_POSITION = Sort.by(Sort.Order.asc("position"), Sort.Order.asc("id"));

    private final RubricCriterionRepository criteria;
    private final QuestionRepository questions;
    private final ExamAccess access;
    private final QuestionSubmissionGuard guard;
    private final Clock clock;

    public RubricService(RubricCriterionRepository criteria, QuestionRepository questions, ExamAccess access,
                         QuestionSubmissionGuard guard, Clock clock) {
        this.criteria = criteria;
        this.questions = questions;
        this.access = access;
        this.guard = guard;
        this.clock = clock;
    }

    // ---- completeness (reused by ST-4) ------------------------------------------------------------------

    /** @throws com.rubricai.common.error.NotFoundException if the question does not exist */
    @Transactional(readOnly = true)
    public boolean isComplete(UUID questionId) {
        Question question = questions.findById(questionId).orElseThrow(() -> Ownership.notFound("Question"));
        return isComplete(question.getMaxMarks(), marksTotal(questionId));
    }

    /** Sum of the question's criteria marks; zero when it has none. */
    @Transactional(readOnly = true)
    public BigDecimal marksTotal(UUID questionId) {
        BigDecimal sum = criteria.sumMarks(questionId);
        return sum == null ? Marks.normalize(BigDecimal.ZERO) : sum;
    }

    /** Totals for many questions with one query. Questions without criteria are absent from the map. */
    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> marksTotals(Collection<UUID> questionIds) {
        Map<UUID, BigDecimal> totals = new HashMap<>();
        if (questionIds.isEmpty()) {
            return totals;
        }
        for (MarksTotal row : criteria.sumMarksByQuestion(questionIds)) {
            totals.put(row.questionId(), row.total());
        }
        return totals;
    }

    /** {@code compareTo}, not {@code equals}: 10 and 10.0 are the same number. */
    public static boolean isComplete(BigDecimal questionMaxMarks, BigDecimal criteriaTotal) {
        return criteriaTotal != null && questionMaxMarks.compareTo(criteriaTotal) == 0;
    }

    // ---- CRUD -------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PageResponse<CriterionResponse> list(UUID questionId, AuthenticatedUser caller, Pageable requested) {
        access.requireOwnedQuestion(questionId, caller);
        return PageResponse.from(
                criteria.findByQuestionId(questionId, PageRequests.of(requested, BY_POSITION)),
                CriterionResponse::from);
    }

    @Transactional
    public CriterionResponse create(UUID questionId, CriterionRequest request, AuthenticatedUser caller) {
        Question question = lockForRubricEdit(questionId, caller);
        BigDecimal marks = checkAgainstQuestion(request.maxMarks(), question);
        int position = criteria.maxPosition(questionId) + 1; // safe: the question row is locked
        RubricCriterion criterion = new RubricCriterion(questionId, request.description(), marks, position,
                clock.instant());
        return CriterionResponse.from(criteria.save(criterion));
    }

    @Transactional
    public CriterionResponse update(UUID questionId, UUID criterionId, CriterionRequest request,
                                    AuthenticatedUser caller) {
        Question question = lockForRubricEdit(questionId, caller);
        RubricCriterion criterion = findCriterion(questionId, criterionId);
        criterion.edit(request.description(), checkAgainstQuestion(request.maxMarks(), question), clock.instant());
        return CriterionResponse.from(criteria.save(criterion));
    }

    @Transactional
    public void delete(UUID questionId, UUID criterionId, AuthenticatedUser caller) {
        lockForRubricEdit(questionId, caller);
        criteria.delete(findCriterion(questionId, criterionId));
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    /**
     * Ownership first (another teacher's question is a 404, never a 409), then the submission lock.
     * The question row stays locked until commit, so a submission-guard check and the write that
     * follows it cannot be separated by a concurrent edit.
     */
    private Question lockForRubricEdit(UUID questionId, AuthenticatedUser caller) {
        Question question = access.requireOwnedQuestionLocked(questionId, caller);
        if (guard.hasSubmissions(questionId)) {
            throw new ConflictException("The question has submissions, so its rubric can no longer be changed");
        }
        return question;
    }

    private RubricCriterion findCriterion(UUID questionId, UUID criterionId) {
        // Looked up by (id, question): a criterion id from a different question is a 404, not a hit.
        return criteria.findByIdAndQuestionId(criterionId, questionId)
                .orElseThrow(() -> Ownership.notFound("Criterion"));
    }

    private static BigDecimal checkAgainstQuestion(BigDecimal requested, Question question) {
        BigDecimal marks = Marks.normalize(requested);
        if (marks.compareTo(question.getMaxMarks()) > 0) {
            throw new InvalidRequestException("maxMarks",
                    "must not exceed the question's maxMarks (" + question.getMaxMarks().toPlainString() + ")");
        }
        return marks;
    }
}
