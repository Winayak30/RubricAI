package com.rubricai.common.error;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a request cannot be processed due to semantic rules, such as submitting an answer to a
 * question whose rubric is incomplete.
 */
public class UnprocessableEntityException extends ApiException {

    public UnprocessableEntityException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "INCOMPLETE_RUBRIC", message);
    }
}
