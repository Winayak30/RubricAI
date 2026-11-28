package com.rubricai.evaluation.review;

import com.rubricai.auth.security.AuthenticatedUser;
import com.rubricai.auth.security.Ownership;
import com.rubricai.auth.user.User;
import com.rubricai.auth.user.UserRepository;
import com.rubricai.common.config.ScoringProperties;
import com.rubricai.common.config.SignalWeights;
import com.rubricai.common.error.InvalidRequestException;
import com.rubricai.common.web.PageRequests;
import com.rubricai.common.web.PageResponse;
import com.rubricai.evaluation.AuditAction;
import com.rubricai.evaluation.CriterionScore;
import com.rubricai.evaluation.CriterionScoreRepository;
import com.rubricai.evaluation.Evaluation;
import com.rubricai.evaluation.EvaluationAudit;
import com.rubricai.evaluation.EvaluationAuditRepository;
import com.rubricai.evaluation.EvaluationRepository;
import com.rubricai.evaluation.EvaluationRepository.ReviewQueueRow;
import com.rubricai.evaluation.EvaluationStatus;
import com.rubricai.evaluation.review.dto.EvaluationDetailResponse;
import com.rubricai.evaluation.review.dto.EvaluationDetailResponse.AuditEntry;
import com.rubricai.evaluation.review.dto.EvaluationDetailResponse.CriterionDetail;
import com.rubricai.evaluation.review.dto.EvaluationDetailResponse.SignalsView;
import com.rubricai.evaluation.review.dto.OverrideRequest;
import com.rubricai.evaluation.review.dto.OverrideRequest.CriterionOverride;
import com.rubricai.evaluation.review.dto.ReviewQueueItem;
import com.rubricai.exam.ExamAccess;
import com.rubricai.exam.Marks;
import com.rubricai.exam.exam.Exam;
import com.rubricai.exam.exam.ExamRepository;
import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.exam.rubric.RubricCriterionRepository;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Teacher review queue, evaluation detail, and override/confirm audit service.
 */
@Service
public class ReviewService {

    private final EvaluationRepository evaluations;
    private final CriterionScoreRepository criterionScores;
    private final EvaluationAuditRepository audits;
    private final SubmissionRepository submissions;
    private final QuestionRepository questions;
    private final ExamRepository exams;
    private final RubricCriterionRepository criteriaRepo;
    private final UserRepository users;
    private final ExamAccess examAccess;
    private final ScoringProperties scoringProps;
    private final Clock clock;

    public ReviewService(EvaluationRepository evaluations,
                         CriterionScoreRepository criterionScores,
                         EvaluationAuditRepository audits,
                         SubmissionRepository submissions,
                         QuestionRepository questions,
                         ExamRepository exams,
                         RubricCriterionRepository criteriaRepo,
                         UserRepository users,
                         ExamAccess examAccess,
                         ScoringProperties scoringProps,
                         Clock clock) {
        this.evaluations = evaluations;
        this.criterionScores = criterionScores;
        this.audits = audits;
        this.submissions = submissions;
        this.questions = questions;
        this.exams = exams;
        this.criteriaRepo = criteriaRepo;
        this.users = users;
        this.examAccess = examAccess;
        this.scoringProps = scoringProps;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewQueueItem> queue(UUID examId, AuthenticatedUser caller, Pageable requested) {
        if (examId != null) {
            examAccess.requireOwnedExam(examId, caller);
        }
        Pageable pageable = PageRequests.of(requested, Sort.unsorted());
        Page<ReviewQueueRow> page = examId == null
                ? evaluations.findReviewQueueByTeacher(caller.id(), pageable)
                : evaluations.findReviewQueueByTeacherAndExam(caller.id(), examId, pageable);

        return PageResponse.from(page, row -> new ReviewQueueItem(
                row.getEvaluationId(),
                row.getSubmissionId(),
                row.getExamId(),
                row.getExamTitle(),
                row.getQuestionId(),
                row.getQuestionText(),
                row.getStudentEmail(),
                row.getTotalAiScore(),
                row.getTotalFinalScore(),
                row.getMaxMarks(),
                row.getConfidence(),
                row.getGap(),
                row.isInjectionFlag(),
                ReviewReasons.derive(row.getConfidence(), row.getGap(), row.isInjectionFlag(), scoringProps),
                row.getCreatedAt()));
    }

    @Transactional(readOnly = true)
    public EvaluationDetailResponse detail(UUID evaluationId, AuthenticatedUser caller) {
        Evaluation eval = evaluations.findById(evaluationId)
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Submission submission = submissions.findById(eval.getSubmissionId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Question question = questions.findById(submission.getQuestionId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Exam exam = exams.findById(question.getExamId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Ownership.requireOwner(exam.getTeacherId(), caller, "Evaluation");

        return buildDetail(eval, submission, question, exam);
    }

    @Transactional
    public EvaluationDetailResponse override(UUID evaluationId, OverrideRequest request, AuthenticatedUser caller) {
        Evaluation eval = evaluations.findById(evaluationId)
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Submission submission = submissions.findById(eval.getSubmissionId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Question question = questions.findById(submission.getQuestionId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Exam exam = exams.findById(question.getExamId())
                .orElseThrow(() -> Ownership.notFound("Evaluation"));
        Ownership.requireOwner(exam.getTeacherId(), caller, "Evaluation");

        if (!request.version().equals(eval.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Evaluation.class, evaluationId);
        }

        String comment = trimToNull(request.comment());
        List<CriterionScore> scoreRows = criterionScores.findByEvaluationId(eval.getId());
        List<CriterionOverride> requestedCriteria = request.criteria();

        // Empty or omitted criteria means CONFIRM (approve as-is).
        if (requestedCriteria == null || requestedCriteria.isEmpty()) {
            // Idempotent-safe: a second CONFIRM on an already REVIEWED evaluation writes no duplicate audit row.
            if (eval.getStatus() == EvaluationStatus.REVIEWED) {
                return buildDetail(eval, submission, question, exam);
            }
            Instant now = clock.instant();
            BigDecimal oldTotal = eval.getTotalFinalScore();
            BigDecimal recomputedTotal = sumFinalScores(scoreRows);
            eval.applyReview(recomputedTotal, caller.id(), now, comment);
            eval = evaluations.saveAndFlush(eval);

            audits.save(new EvaluationAudit(
                    eval.getId(), null, caller.id(), AuditAction.CONFIRM, oldTotal, recomputedTotal, comment, now));
            return buildDetail(eval, submission, question, exam);
        }

        Map<UUID, CriterionScore> scoreByCriterionId = scoreRows.stream()
                .collect(Collectors.toMap(CriterionScore::getCriterionId, cs -> cs));
        Map<UUID, RubricCriterion> rubricById = criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(question.getId())
                .stream()
                .collect(Collectors.toMap(RubricCriterion::getId, c -> c));

        Instant now = clock.instant();
        Set<UUID> seen = new HashSet<>();
        List<EvaluationAudit> auditRows = new ArrayList<>();

        for (CriterionOverride item : requestedCriteria) {
            if (!seen.add(item.criterionId())) {
                throw new InvalidRequestException("criteria", "Duplicate criterionId: " + item.criterionId());
            }
            CriterionScore scoreRow = scoreByCriterionId.get(item.criterionId());
            RubricCriterion rubric = rubricById.get(item.criterionId());
            if (scoreRow == null || rubric == null) {
                throw new InvalidRequestException("criteria", "Unknown criterionId: " + item.criterionId());
            }
            BigDecimal newScore = Marks.normalize(item.finalScore());
            if (newScore.signum() < 0 || newScore.compareTo(rubric.getMaxMarks()) > 0) {
                throw new InvalidRequestException("criteria",
                        "finalScore for criterion " + item.criterionId() + " must be between 0 and "
                                + rubric.getMaxMarks().toPlainString());
            }
            BigDecimal oldScore = scoreRow.getFinalScore();
            if (oldScore.compareTo(newScore) != 0) {
                // Never touches aiScore; updates only finalScore and writes an audit row.
                scoreRow.overrideFinalScore(newScore);
                auditRows.add(new EvaluationAudit(
                        eval.getId(),
                        item.criterionId(),
                        caller.id(),
                        AuditAction.OVERRIDE,
                        oldScore,
                        newScore,
                        trimToNull(item.reason()),
                        now));
            }
        }

        BigDecimal oldTotal = eval.getTotalFinalScore();
        BigDecimal recomputedTotal = sumFinalScores(scoreRows);
        eval.applyReview(recomputedTotal, caller.id(), now, comment);

        criterionScores.saveAll(scoreRows);
        eval = evaluations.saveAndFlush(eval);

        auditRows.add(new EvaluationAudit(
                eval.getId(), null, caller.id(), AuditAction.OVERRIDE, oldTotal, recomputedTotal, comment, now));
        audits.saveAll(auditRows);

        return buildDetail(eval, submission, question, exam);
    }

    private EvaluationDetailResponse buildDetail(Evaluation eval,
                                                 Submission submission,
                                                 Question question,
                                                 Exam exam) {
        String studentEmail = users.findById(submission.getStudentId())
                .map(User::getEmail)
                .orElse("");

        List<RubricCriterion> orderedRubric = criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(question.getId());
        Map<UUID, CriterionScore> scoreByCriterion = criterionScores.findByEvaluationId(eval.getId()).stream()
                .collect(Collectors.toMap(CriterionScore::getCriterionId, cs -> cs));

        List<CriterionDetail> criteriaDetails = new ArrayList<>(orderedRubric.size());
        for (RubricCriterion rubric : orderedRubric) {
            CriterionScore cs = scoreByCriterion.get(rubric.getId());
            if (cs != null) {
                criteriaDetails.add(new CriterionDetail(
                        rubric.getId(),
                        rubric.getDescription(),
                        rubric.getMaxMarks(),
                        cs.getAiScore(),
                        cs.getFinalScore(),
                        cs.getJustification(),
                        cs.getEvidence()));
            }
        }

        BigDecimal expectedRatio = computeExpectedRatio(eval.getSemanticSim(), eval.getKeywordCov());
        SignalsView signals = new SignalsView(
                eval.getSemanticSim(),
                eval.getKeywordCov(),
                eval.getLlmRatio(),
                expectedRatio,
                eval.getGap(),
                eval.getLlmSelfConfidence(),
                eval.getConfidence(),
                scoringProps.confidenceThreshold(),
                scoringProps.gapThreshold());

        List<AuditEntry> auditHistory = audits.findByEvaluationIdOrderByCreatedAtAscIdAsc(eval.getId()).stream()
                .map(a -> new AuditEntry(
                        a.getId(),
                        a.getCriterionId(),
                        a.getTeacherId(),
                        a.getAction(),
                        a.getOldFinalScore(),
                        a.getNewFinalScore(),
                        a.getReason(),
                        a.getCreatedAt()))
                .toList();

        return new EvaluationDetailResponse(
                eval.getId(),
                submission.getId(),
                exam.getId(),
                exam.getTitle(),
                question.getId(),
                question.getText(),
                question.getModelAnswer(),
                studentEmail,
                submission.getAnswerText(),
                eval.getStatus(),
                submission.isInjectionFlag(),
                eval.getVersion(),
                eval.getTotalAiScore(),
                eval.getTotalFinalScore(),
                question.getMaxMarks(),
                signals,
                ReviewReasons.derive(eval.getConfidence(), eval.getGap(), submission.isInjectionFlag(), scoringProps),
                criteriaDetails,
                auditHistory,
                eval.getReviewedBy(),
                eval.getReviewedAt(),
                eval.getReviewComment(),
                eval.getCreatedAt(),
                eval.getUpdatedAt());
    }

    private BigDecimal computeExpectedRatio(BigDecimal semanticSim, BigDecimal keywordCov) {
        if (keywordCov == null) {
            return semanticSim.setScale(4, RoundingMode.HALF_UP);
        }
        SignalWeights weights = scoringProps.weights();
        return weights.semantic().multiply(semanticSim)
                .add(weights.keyword().multiply(keywordCov))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal sumFinalScores(List<CriterionScore> rows) {
        BigDecimal sum = BigDecimal.ZERO;
        for (CriterionScore cs : rows) {
            sum = sum.add(cs.getFinalScore());
        }
        return Marks.normalize(sum);
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
