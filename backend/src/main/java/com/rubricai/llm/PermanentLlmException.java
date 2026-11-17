package com.rubricai.llm;

/**
 * The model call failed and repeating it cannot help (bad request, bad or missing credentials,
 * unknown model, wrong embedding dimension). The worker sends these straight to the dead letter
 * stream without retrying (ST-5).
 *
 * <p>The message must never contain the API key, a prompt or the student's answer.
 */
public class PermanentLlmException extends RuntimeException {

    public PermanentLlmException(String message) {
        super(message);
    }

    public PermanentLlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
