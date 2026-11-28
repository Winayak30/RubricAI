package com.rubricai.evaluation.worker;

/**
 * Computes capped exponential backoff delays for stream retry reclaim:
 * {@code min(capMs, baseMs * 2^(deliveryCount - 1))}.
 */
public final class BackoffCalculator {

    private BackoffCalculator() {
    }

    public static long delayMs(long deliveryCount, long baseMs, long capMs) {
        if (baseMs <= 0) {
            throw new IllegalArgumentException("baseMs must be positive");
        }
        if (capMs <= 0) {
            throw new IllegalArgumentException("capMs must be positive");
        }
        long effectiveAttempt = Math.max(1L, deliveryCount);
        long delay = baseMs;
        for (long i = 1; i < effectiveAttempt; i++) {
            if (delay >= capMs) {
                return capMs;
            }
            if (delay > Long.MAX_VALUE / 2) {
                return capMs;
            }
            delay *= 2;
        }
        return Math.min(capMs, delay);
    }
}
