package com.rubricai.evaluation.review;

import com.rubricai.common.config.ScoringProperties;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Derives human-review reason codes using the exact {@link ScoringProperties} thresholds.
 */
public final class ReviewReasons {

    public static final String LOW_CONFIDENCE = "LOW_CONFIDENCE";
    public static final String LARGE_GAP = "LARGE_GAP";
    public static final String INJECTION_SUSPECTED = "INJECTION_SUSPECTED";

    private ReviewReasons() {
    }

    public static List<String> derive(BigDecimal confidence,
                                      BigDecimal gap,
                                      boolean injectionFlag,
                                      ScoringProperties scoringProps) {
        List<String> reasons = new ArrayList<>(3);
        if (confidence.compareTo(BigDecimal.valueOf(scoringProps.confidenceThreshold())) < 0) {
            reasons.add(LOW_CONFIDENCE);
        }
        if (gap.compareTo(BigDecimal.valueOf(scoringProps.gapThreshold())) > 0) {
            reasons.add(LARGE_GAP);
        }
        if (injectionFlag) {
            reasons.add(INJECTION_SUSPECTED);
        }
        return List.copyOf(reasons);
    }
}
