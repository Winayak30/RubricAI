package com.rubricai.llm;

/** Access to the grading model. Implementations: {@code MockLlmClient} (mock profile) and the real HTTP client. */
public interface LlmClient {

    /**
     * Sends the request to the model and returns its raw text output.
     *
     * @throws TransientLlmException if a retry may succeed
     * @throws PermanentLlmException if a retry cannot succeed
     */
    LlmResult evaluate(LlmRequest request);
}
