package com.rubricai.llm.openai;

/** Test-only access to the package-private classes of the real client, for context-runner tests. */
public final class LlmStartupCheckAccess {

    private LlmStartupCheckAccess() {
    }

    /** Everything under {@code llm.openai} that is a Spring component or configuration. */
    public static Class<?>[] allLlmOpenAiClasses() {
        return new Class<?>[] {OpenAiClientConfig.class, OpenAiLlmClient.class, OpenAiEmbeddingClient.class,
                LlmStartupCheck.class};
    }
}
