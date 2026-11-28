package com.rubricai.evaluation.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import com.rubricai.common.config.ScoringProperties;
import com.rubricai.evaluation.EvaluationStatus;
import com.rubricai.evaluation.scoring.HybridScorer.CriterionInput;
import com.rubricai.evaluation.scoring.HybridScorer.ScoringOutcome;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScoringAndConfidenceTest {

    private final HybridScorer scorer = new HybridScorer(
            new ScoringProperties(0.65, 0.35, "semantic=0.67,keyword=0.33"));

    @Test
    void specReferenceVectorProducesExpectedSignalsAndAutoApproved() {
        List<CriterionInput> criteria = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("5.0"), "Good", "quote1"),
                new CriterionInput(UUID.randomUUID(), new BigDecimal("3.0"), "Fair", "quote2"));

        ScoringOutcome out = scorer.score(
                criteria,
                new BigDecimal("10.0"),
                new BigDecimal("0.9"),
                0.75,
                new BigDecimal("0.5"),
                false,
                0);

        assertThat(out.totalAiScore()).isEqualByComparingTo("8.0");
        assertThat(out.llmRatio()).isEqualByComparingTo("0.8000");
        assertThat(out.signalRatio()).isEqualByComparingTo("0.6675");
        assertThat(out.gap()).isEqualByComparingTo("0.133"); // 0.1325 rounded to 3 decimals
        assertThat(out.confidence()).isEqualByComparingTo("0.887");
        assertThat(out.status()).isEqualTo(EvaluationStatus.AUTO_APPROVED);
    }

    @Test
    void totalAiScoreIsSumOfCriteriaAndNeverModifiedBySignals() {
        List<CriterionInput> criteria = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("4.5"), "J1", "q1"),
                new CriterionInput(UUID.randomUUID(), new BigDecimal("3.5"), "J2", "q2"));

        ScoringOutcome lowSignals = scorer.score(criteria, new BigDecimal("10.0"), new BigDecimal("0.95"),
                0.05, BigDecimal.ZERO, false, 0);
        ScoringOutcome highSignals = scorer.score(criteria, new BigDecimal("10.0"), new BigDecimal("0.95"),
                0.99, BigDecimal.ONE, false, 0);

        assertThat(lowSignals.totalAiScore()).isEqualByComparingTo("8.0");
        assertThat(highSignals.totalAiScore()).isEqualByComparingTo("8.0");
        assertThat(lowSignals.status()).isEqualTo(EvaluationStatus.NEEDS_REVIEW);
    }

    @Test
    void noKeywordsUsesSemanticSimilarityDirectly() {
        List<CriterionInput> criteria = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("7.0"), "J1", "q1"));

        ScoringOutcome out = scorer.score(criteria, new BigDecimal("10.0"), new BigDecimal("0.9"),
                0.70, null, false, 0);

        assertThat(out.keywordCov()).isNull();
        assertThat(out.signalRatio()).isEqualByComparingTo("0.7000");
        assertThat(out.gap()).isEqualByComparingTo("0.000");
        assertThat(out.status()).isEqualTo(EvaluationStatus.AUTO_APPROVED);
    }

    @Test
    void gapAndConfidenceBoundariesFollowStrictComparisons() {
        // Confidence boundary: 0.65 -> AUTO_APPROVED, 0.649 -> NEEDS_REVIEW
        assertThat(ConfidenceCalculator.compute(new BigDecimal("0.75"), new BigDecimal("0.50"), 0))
                .isEqualByComparingTo("0.65");
        assertThat(ConfidenceCalculator.compute(new BigDecimal("0.9"), new BigDecimal("0.1325"), 2))
                .isEqualByComparingTo("0.687");
        assertThat(ConfidenceCalculator.compute(new BigDecimal("0.9"), new BigDecimal("0.1325"), 9))
                .isEqualByComparingTo("0");

        List<CriterionInput> halfMarks = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("5.0"), "J", "q"));

        // Exactly gap = 0.35 (0.50 - 0.15) with confidence > 0.65 -> AUTO_APPROVED
        ScoringOutcome exactGap = scorer.score(halfMarks, new BigDecimal("10.0"), new BigDecimal("1.0"),
                0.15, null, false, 0);
        assertThat(exactGap.gap()).isEqualByComparingTo("0.350");
        assertThat(exactGap.status()).isEqualTo(EvaluationStatus.AUTO_APPROVED);

        // Gap = 0.351 (0.50 - 0.149) with confidence > 0.65 -> NEEDS_REVIEW
        ScoringOutcome overGap = scorer.score(halfMarks, new BigDecimal("10.0"), new BigDecimal("1.0"),
                0.149, null, false, 0);
        assertThat(overGap.status()).isEqualTo(EvaluationStatus.NEEDS_REVIEW);

        // Confidence = 0.65 (0.6*0.75 + 0.4*(1 - 0.50))? Keep gap = 0.25 so gap <= 0.35:
        // 0.6*x + 0.4*(1 - 0.25) = 0.65 => 0.6*x + 0.30 = 0.65 => x = 0.35/0.6; simpler: gap = 0.0:
        // 0.6*self + 0.4*(1.0) = 0.65 => self = 0.25/0.6; or unverified penalty:
        // self = 0.75, sim = 0.50 (gap 0.00): 0.6*0.75 + 0.4*1.0 = 0.85, minus 2*0.1 = 0.65 -> AUTO_APPROVED
        ScoringOutcome exactConf = scorer.score(halfMarks, new BigDecimal("10.0"), new BigDecimal("0.75"),
                0.50, null, false, 2);
        assertThat(exactConf.confidence()).isEqualByComparingTo("0.650");
        assertThat(exactConf.status()).isEqualTo(EvaluationStatus.AUTO_APPROVED);

        // self = 0.748 -> 0.6*0.748 + 0.4 = 0.8488, minus 0.2 = 0.6488 < 0.65 -> NEEDS_REVIEW
        ScoringOutcome underConf = scorer.score(halfMarks, new BigDecimal("10.0"), new BigDecimal("0.748"),
                0.50, null, false, 2);
        assertThat(underConf.status()).isEqualTo(EvaluationStatus.NEEDS_REVIEW);
    }

    @Test
    void injectionFlagForcesNeedsReviewEvenWithHighConfidence() {
        List<CriterionInput> criteria = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("10.0"), "J", "q"));

        ScoringOutcome out = scorer.score(criteria, new BigDecimal("10.0"), new BigDecimal("1.0"),
                1.0, BigDecimal.ONE, true, 0);

        assertThat(out.confidence()).isEqualByComparingTo("1.000");
        assertThat(out.gap()).isEqualByComparingTo("0.000");
        assertThat(out.status()).isEqualTo(EvaluationStatus.NEEDS_REVIEW);
    }

    @Test
    void usesConfiguredWeightsInsteadOfHardcodedValues() {
        HybridScorer custom = new HybridScorer(new ScoringProperties(0.65, 0.35, "semantic=0.20,keyword=0.80"));
        List<CriterionInput> criteria = List.of(
                new CriterionInput(UUID.randomUUID(), new BigDecimal("5.0"), "J", "q"));

        ScoringOutcome out = custom.score(criteria, new BigDecimal("10.0"), new BigDecimal("0.9"),
                0.5, new BigDecimal("1.0"), false, 0);

        // 0.20*0.5 + 0.80*1.0 = 0.9000
        assertThat(out.signalRatio()).isEqualByComparingTo("0.9000");
        assertThat(out.gap()).isEqualByComparingTo("0.400");
        assertThat(out.status()).isEqualTo(EvaluationStatus.NEEDS_REVIEW);
    }
}
