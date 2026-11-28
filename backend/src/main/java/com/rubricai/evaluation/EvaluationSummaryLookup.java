package com.rubricai.evaluation;

import com.rubricai.exam.question.Question;
import com.rubricai.exam.question.QuestionRepository;
import com.rubricai.exam.rubric.RubricCriterion;
import com.rubricai.exam.rubric.RubricCriterionRepository;
import com.rubricai.submission.Submission;
import com.rubricai.submission.SubmissionEvaluationLookup;
import com.rubricai.submission.SubmissionRepository;
import com.rubricai.submission.dto.SubmissionEvaluationView;
import com.rubricai.submission.dto.SubmissionEvaluationView.CriterionSummary;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides student-safe evaluation summaries to {@code submission} without leaking answer-key fields
 * or internal scoring signals, and hides all scores while an evaluation is {@code NEEDS_REVIEW}.
 */
@Component
public class EvaluationSummaryLookup implements SubmissionEvaluationLookup {

    private final EvaluationRepository evaluations;
    private final CriterionScoreRepository criterionScores;
    private final SubmissionRepository submissions;
    private final QuestionRepository questions;
    private final RubricCriterionRepository criteriaRepo;

    public EvaluationSummaryLookup(EvaluationRepository evaluations,
                                   CriterionScoreRepository criterionScores,
                                   SubmissionRepository submissions,
                                   QuestionRepository questions,
                                   RubricCriterionRepository criteriaRepo) {
        this.evaluations = evaluations;
        this.criterionScores = criterionScores;
        this.submissions = submissions;
        this.questions = questions;
        this.criteriaRepo = criteriaRepo;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SubmissionEvaluationView> findForSubmission(UUID submissionId) {
        return evaluations.findBySubmissionId(submissionId).map(eval -> {
            if (eval.getStatus() == EvaluationStatus.NEEDS_REVIEW) {
                return SubmissionEvaluationView.pendingReview();
            }
            UUID questionId = submissions.findById(submissionId)
                    .map(Submission::getQuestionId)
                    .orElse(null);
            BigDecimal maxMarks = questionId == null
                    ? null
                    : questions.findById(questionId).map(Question::getMaxMarks).orElse(null);

            Map<UUID, RubricCriterion> rubricById = questionId == null
                    ? Map.of()
                    : criteriaRepo.findByQuestionIdOrderByPositionAscIdAsc(questionId).stream()
                            .collect(Collectors.toMap(RubricCriterion::getId, c -> c, (a, b) -> a));

            List<CriterionSummary> items = criterionScores.findByEvaluationId(eval.getId()).stream()
                    .sorted((a, b) -> Integer.compare(
                            rubricById.containsKey(a.getCriterionId())
                                    ? rubricById.get(a.getCriterionId()).getPosition()
                                    : Integer.MAX_VALUE,
                            rubricById.containsKey(b.getCriterionId())
                                    ? rubricById.get(b.getCriterionId()).getPosition()
                                    : Integer.MAX_VALUE))
                    .map(cs -> {
                        RubricCriterion rc = rubricById.get(cs.getCriterionId());
                        return new CriterionSummary(
                                cs.getCriterionId(),
                                rc != null ? rc.getDescription() : null,
                                rc != null ? rc.getMaxMarks() : null,
                                cs.getFinalScore(),
                                cs.getJustification(),
                                cs.getEvidence());
                    })
                    .toList();

            return new SubmissionEvaluationView(
                    eval.getStatus().name(),
                    eval.getTotalFinalScore(),
                    maxMarks,
                    items);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, SubmissionEvaluationView> findForSubmissions(Collection<UUID> submissionIds) {
        Map<UUID, SubmissionEvaluationView> result = new HashMap<>();
        if (submissionIds == null || submissionIds.isEmpty()) {
            return result;
        }
        List<Evaluation> evalList = evaluations.findBySubmissionIdIn(submissionIds);
        if (evalList.isEmpty()) {
            return result;
        }

        List<Evaluation> visibleEvals = evalList.stream()
                .filter(e -> e.getStatus() != EvaluationStatus.NEEDS_REVIEW)
                .toList();

        Map<UUID, List<CriterionScore>> scoresByEval = visibleEvals.isEmpty()
                ? Map.of()
                : criterionScores.findByEvaluationIdIn(visibleEvals.stream().map(Evaluation::getId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(CriterionScore::getEvaluationId));

        Map<UUID, UUID> questionIdBySubId = submissions.findAllById(
                        visibleEvals.stream().map(Evaluation::getSubmissionId).toList())
                .stream()
                .collect(Collectors.toMap(Submission::getId, Submission::getQuestionId));

        Map<UUID, BigDecimal> maxMarksByQuestionId = questionIdBySubId.isEmpty()
                ? Map.of()
                : questions.findAllById(questionIdBySubId.values()).stream()
                        .collect(Collectors.toMap(Question::getId, Question::getMaxMarks));

        Map<UUID, RubricCriterion> rubricById = questionIdBySubId.isEmpty()
                ? Map.of()
                : criteriaRepo.findAllById(scoresByEval.values().stream()
                        .flatMap(List::stream)
                        .map(CriterionScore::getCriterionId)
                        .collect(Collectors.toSet()))
                        .stream()
                        .collect(Collectors.toMap(RubricCriterion::getId, c -> c));

        for (Evaluation eval : evalList) {
            if (eval.getStatus() == EvaluationStatus.NEEDS_REVIEW) {
                result.put(eval.getSubmissionId(), SubmissionEvaluationView.pendingReview());
                continue;
            }
            UUID questionId = questionIdBySubId.get(eval.getSubmissionId());
            BigDecimal maxMarks = questionId == null ? null : maxMarksByQuestionId.get(questionId);
            List<CriterionSummary> items = scoresByEval.getOrDefault(eval.getId(), List.of()).stream()
                    .sorted((a, b) -> Integer.compare(
                            rubricById.containsKey(a.getCriterionId())
                                    ? rubricById.get(a.getCriterionId()).getPosition()
                                    : Integer.MAX_VALUE,
                            rubricById.containsKey(b.getCriterionId())
                                    ? rubricById.get(b.getCriterionId()).getPosition()
                                    : Integer.MAX_VALUE))
                    .map(cs -> {
                        RubricCriterion rc = rubricById.get(cs.getCriterionId());
                        return new CriterionSummary(
                                cs.getCriterionId(),
                                rc != null ? rc.getDescription() : null,
                                rc != null ? rc.getMaxMarks() : null,
                                cs.getFinalScore(),
                                cs.getJustification(),
                                cs.getEvidence());
                    })
                    .toList();
            result.put(eval.getSubmissionId(), new SubmissionEvaluationView(
                    eval.getStatus().name(),
                    eval.getTotalFinalScore(),
                    maxMarks,
                    items));
        }
        return result;
    }
}
