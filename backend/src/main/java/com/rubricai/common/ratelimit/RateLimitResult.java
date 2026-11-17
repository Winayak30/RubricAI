package com.rubricai.common.ratelimit;

/**
 * Outcome of one rate-limit check.
 *
 * @param allowed           false once the caller has used up its allowance for the current window
 * @param retryAfterSeconds seconds until the window resets (at least 1), meaningful when not allowed
 */
public record RateLimitResult(boolean allowed, long retryAfterSeconds) {
}
