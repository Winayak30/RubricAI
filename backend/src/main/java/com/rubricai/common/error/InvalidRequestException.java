package com.rubricai.common.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * A rule that bean validation cannot express because it needs data (for example "a criterion cannot
 * be worth more than its question") or normalisation first (keywords). Handled like any validation
 * failure: 400 with {@code fieldErrors}.
 */
public class InvalidRequestException extends ApiException {

    private final transient List<ApiError.FieldError> fieldErrors;

    public InvalidRequestException(String field, String message) {
        super(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed");
        this.fieldErrors = List.of(new ApiError.FieldError(field, message));
    }

    public List<ApiError.FieldError> getFieldErrors() {
        return fieldErrors;
    }
}
