package com.rubricai.common.config;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

/**
 * Weights used to combine semantic similarity and keyword coverage into {@code signal_ratio}.
 * Parsed from the SIGNAL_WEIGHTS env var, format {@code semantic=0.67,keyword=0.33}.
 */
public record SignalWeights(BigDecimal semantic, BigDecimal keyword) {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.000001");

    /**
     * @throws IllegalArgumentException if the string is malformed, a key is missing/unknown/duplicated,
     *                                  a weight is negative, or the weights do not sum to 1.
     */
    public static SignalWeights parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("SIGNAL_WEIGHTS must not be blank");
        }
        BigDecimal semantic = null;
        BigDecimal keyword = null;
        Set<String> seen = new HashSet<>();
        for (String part : raw.split(",", -1)) {
            String[] kv = part.split("=", -1);
            if (kv.length != 2) {
                throw new IllegalArgumentException(
                        "SIGNAL_WEIGHTS entry '" + part.trim() + "' must look like name=value");
            }
            String key = kv[0].trim().toLowerCase();
            if (!seen.add(key)) {
                throw new IllegalArgumentException("SIGNAL_WEIGHTS has duplicate key '" + key + "'");
            }
            BigDecimal value = parseWeight(key, kv[1].trim());
            switch (key) {
                case "semantic" -> semantic = value;
                case "keyword" -> keyword = value;
                default -> throw new IllegalArgumentException(
                        "SIGNAL_WEIGHTS has unknown key '" + key + "' (expected semantic and keyword)");
            }
        }
        if (semantic == null || keyword == null) {
            throw new IllegalArgumentException("SIGNAL_WEIGHTS must define both semantic and keyword");
        }
        BigDecimal sum = semantic.add(keyword);
        if (sum.subtract(BigDecimal.ONE).abs().compareTo(TOLERANCE) > 0) {
            throw new IllegalArgumentException("SIGNAL_WEIGHTS must sum to 1.0 but sum to " + sum.toPlainString());
        }
        return new SignalWeights(semantic, keyword);
    }

    private static BigDecimal parseWeight(String key, String text) {
        BigDecimal value;
        try {
            value = new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("SIGNAL_WEIGHTS value for '" + key + "' is not a number: '" + text + "'");
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException("SIGNAL_WEIGHTS value for '" + key + "' must not be negative");
        }
        return value;
    }
}
