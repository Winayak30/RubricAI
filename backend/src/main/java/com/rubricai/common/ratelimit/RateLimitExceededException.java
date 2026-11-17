package com.rubricai.common.ratelimit;

import com.rubricai.common.error.ApiException;
import org.springframework.http.HttpStatus;

/** Thrown when a rate limit is exceeded. The handler turns it into 429 with a {@code Retry-After} header. */
public class RateLimitExceededException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitExceededException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts. Try again later.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
