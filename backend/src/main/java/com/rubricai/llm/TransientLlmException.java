package com.rubricai.llm;

/**
 * The model call failed for a reason that may go away on its own (timeout, I/O error, rate limit,
 * provider 5xx, unreadable response). The stream worker retries these with backoff (ST-5).
 *
 * <p>The message must never contain the API key, a prompt or the student's answer, because it ends up
 * in logs and in {@code evaluation} failure reasons.
 */
public class TransientLlmException extends RuntimeException {

    public TransientLlmException(String message) {
        super(message);
    }

    public TransientLlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
