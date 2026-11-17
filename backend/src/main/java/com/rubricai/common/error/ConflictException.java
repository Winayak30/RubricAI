package com.rubricai.common.error;

import org.springframework.http.HttpStatus;

/** State conflict: duplicate, idempotency-key reuse with a different body, locked rubric, etc. */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, "CONFLICT", message);
    }
}
