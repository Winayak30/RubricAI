package com.rubricai.llm;

/** Access to the embedding model. Vectors must match the {@code vector(N)} column of the database. */
public interface EmbeddingClient {

    /**
     * @return a vector of exactly {@link #dimension()} values
     * @throws TransientLlmException if a retry may succeed
     * @throws PermanentLlmException if a retry cannot succeed, including a wrong vector length
     */
    float[] embed(String text);

    /** The expected vector length. It must equal the {@code vector(N)} size in the Flyway migration. */
    int dimension();
}
