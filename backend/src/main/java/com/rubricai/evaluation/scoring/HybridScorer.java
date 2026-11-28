package com.rubricai.evaluation.scoring;

import com.rubricai.common.config.ScoringProperties;
import com.rubricai.common.config.SignalWeights;
import com.rubricai.evaluation.EvaluationStatus;
import com.rubricai.exam.Marks;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Computes validating signals, {@code gap}, {@code confidence}, and {@link EvaluationStatus}.
 *
 * <p><strong>Invariant:</strong> {@code totalAiScore} is always the exact sum of the LLM's criterion
 * scores. Embedding similarity and keyword coverage only validate it and never change the total.
 */
@Service
public class HybridScorer {

    private final ScoringProperties scoringProps;

    public HybridScorer(ScoringProperties scoringProps) {
        this.scoringProps = scoringProps;
    }

    public record CriterionInput(UUID criterionId, BigDecimal aiScore, String justification, String evidence) {
    }

    public record ScoringOutcome(
            BigDecimal totalAiScore,
            BigDecimal llmRatio,
            BigDecimal semanticSim,
            BigDecimal keywordCov,
            BigDecimal signalRatio,
            BigDecimal gap,
            BigDecimal llmSelfConfidence,
            BigDecimal confidence,
            EvaluationStatus status) {
    }

    public ScoringOutcome score(List<CriterionInput> criteria,
                                BigDecimal questionMaxMarks,
                                BigDecimal llmSelfConfidence,
                                double semanticSimValue,
                                BigDecimal keywordCovNullable,
                                boolean injectionFlag,
                                int unverifiedCriteriaCount) {
        BigDecimal totalAiScore = BigDecimal.ZERO;
        for (CriterionInput c : criteria) {
            totalAiScore = totalAiScore.add(c.aiScore());
        }
        totalAiScore = Marks.normalize(totalAiScore);

        BigDecimal llmRatio = ConfidenceCalculator.clampZeroToOne(
                totalAiScore.divide(questionMaxMarks, 10, RoundingMode.HALF_UP));

        BigDecimal semanticSim = ConfidenceCalculator.clampZeroToOne(BigDecimal.valueOf(semanticSimValue));
        BigDecimal keywordCov = keywordCovNullable == null
                ? null
                : ConfidenceCalculator.clampZeroToOne(keywordCovNullable);

        SignalWeights weights = scoringProps.weights();
        BigDecimal signalRatio = keywordCov == null
                ? semanticSim
                : ConfidenceCalculator.clampZeroToOne(
                        weights.semantic().multiply(semanticSim).add(weights.keyword().multiply(keywordCov)));

        BigDecimal gap = llmRatio.subtract(signalRatio).abs();
        BigDecimal clampedSelf = ConfidenceCalculator.clampZeroToOne(llmSelfConfidence);
        BigDecimal confidence = ConfidenceCalculator.compute(clampedSelf, gap, unverifiedCriteriaCount);

        boolean needsReview = injectionFlag
                || confidence.compareTo(BigDecimal.valueOf(scoringProps.confidenceThreshold())) < 0
                || gap.compareTo(BigDecimal.valueOf(scoringProps.gapThreshold())) > 0;

        EvaluationStatus status = needsReview ? EvaluationStatus.NEEDS_REVIEW : EvaluationStatus.AUTO_APPROVED;

        return new ScoringOutcome(
                totalAiScore,
                llmRatio.setScale(4, RoundingMode.HALF_UP),
                semanticSim.setScale(4, RoundingMode.HALF_UP),
                keywordCov == null ? null : keywordCov.setScale(4, RoundingMode.HALF_UP),
                signalRatio.setScale(4, RoundingMode.HALF_UP),
                gap.setScale(3, RoundingMode.HALF_UP),
                clampedSelf.setScale(4, RoundingMode.HALF_UP),
                confidence.setScale(3, RoundingMode.HALF_UP),
                status);
    }
}
