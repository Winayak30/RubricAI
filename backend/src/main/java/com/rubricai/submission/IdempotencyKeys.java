package com.rubricai.submission;

import com.rubricai.common.error.InvalidRequestException;

/**
 * Validates Idempotency-Key headers (1-100 printable ASCII characters).
 */
public final class IdempotencyKeys {

    private IdempotencyKeys() {
    }

    public static void validate(String key) {
        if (key == null || key.isEmpty() || key.length() > 100) {
            throw new InvalidRequestException("idempotencyKey",
                    "Idempotency-Key header must be between 1 and 100 characters");
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < 32 || c > 126) {
                throw new InvalidRequestException("idempotencyKey",
                        "Idempotency-Key header must contain only printable characters");
            }
        }
    }
}
