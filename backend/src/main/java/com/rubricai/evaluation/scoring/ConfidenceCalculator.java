package com.rubricai.evaluation.scoring;

import java.math.BigDecimal;

/**
 * Computes final evaluation confidence per {@code spec.md}:
 * {@code clamp(0.6 * llmSelfConfidence + 0.4 * (1 - gap), 0, 1)}, followed by a {@code 0.1} penalty
 * per unverified criterion quote (floored at {@code 0}).
 */
public final class ConfidenceCalculator {

    private static final BigDecimal LLM_SELF_WEIGHT = new BigDecimal("0.6");
    private static final BigDecimal AGREEMENT_WEIGHT = new BigDecimal("0.4");
    private static final BigDecimal EVIDENCE_PENALTY = new BigDecimal("0.1");

    private ConfidenceCalculator() {
    }

    public static BigDecimal compute(BigDecimal llmSelfConfidence, BigDecimal gap, int unverifiedCriteriaCount) {
        BigDecimal self = clampZeroToOne(llmSelfConfidence);
        BigDecimal agreement = BigDecimal.ONE.subtract(clampZeroToOne(gap));

        BigDecimal base = clampZeroToOne(
                LLM_SELF_WEIGHT.multiply(self).add(AGREEMENT_WEIGHT.multiply(agreement)));

        if (unverifiedCriteriaCount <= 0) {
            return base;
        }
        BigDecimal penalty = EVIDENCE_PENALTY.multiply(BigDecimal.valueOf(unverifiedCriteriaCount));
        BigDecimal penalized = base.subtract(penalty);
        return penalized.signum() < 0 ? BigDecimal.ZERO : penalized;
    }

    static BigDecimal clampZeroToOne(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }
}
