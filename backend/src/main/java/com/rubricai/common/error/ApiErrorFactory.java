package com.rubricai.common.error;

import com.rubricai.common.web.TraceIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Builds {@link ApiError} bodies in one place. Used by {@link GlobalExceptionHandler} (controller
 * errors) and by the security handlers (401/403 raised in the filter chain, before any controller),
 * so every error has the same shape and carries the request's trace id.
 */
@Component
public class ApiErrorFactory {

    private final Clock clock;

    public ApiErrorFactory(Clock clock) {
        this.clock = clock;
    }

    public ApiError create(HttpStatus status, String code, String message, String path,
                           List<ApiError.FieldError> fieldErrors) {
        return new ApiError(Instant.now(clock), status.value(), code, message, path,
                MDC.get(TraceIdFilter.MDC_KEY), fieldErrors);
    }

    /** Same body for a missing, malformed, tampered or expired token, so a caller learns nothing about why. */
    public ApiError unauthorized(String path) {
        return create(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required", path, List.of());
    }

    public ApiError forbidden(String path) {
        return create(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not have permission to perform this action",
                path, List.of());
    }
}
