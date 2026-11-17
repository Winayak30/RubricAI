package com.rubricai.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * The single error body returned by every failing endpoint:
 * {@code {timestamp, status, code, message, path, traceId, fieldErrors:[{field, message}]}}.
 * {@code fieldErrors} is an empty list when the error is not a validation failure.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        String traceId,
        List<FieldError> fieldErrors) {

    public record FieldError(String field, String message) {
    }
}
