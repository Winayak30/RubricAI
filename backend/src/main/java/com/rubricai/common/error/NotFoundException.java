package com.rubricai.common.error;

import org.springframework.http.HttpStatus;

/**
 * Resource does not exist, or exists but belongs to someone else. Both cases deliberately look the
 * same so a caller cannot probe for other users' ids.
 */
public class NotFoundException extends ApiException {

    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }
}
