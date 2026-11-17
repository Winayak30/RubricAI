package com.rubricai.llm.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.EmbeddingClient;
import com.rubricai.llm.PermanentLlmException;
import com.rubricai.llm.TransientLlmException;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Calls an OpenAI-compatible {@code POST {base}/embeddings}. */
@Component
@Profile("!mock")
public class OpenAiEmbeddingClient implements EmbeddingClient {

    private final RestClient restClient;
    private final String model;
    private final int dimension;

    public OpenAiEmbeddingClient(@Qualifier("openAiRestClient") RestClient restClient, LlmProperties properties) {
        this.restClient = restClient;
        this.model = properties.embeddingModel();
        this.dimension = properties.embeddingDimension();
    }

    @Override
    public float[] embed(String text) {
        Map<String, Object> body = Map.of(
                "model", String.valueOf(model),
                "input", text,
                // Ask for exactly the size of the database column.
                "dimensions", dimension);

        JsonNode response = OpenAiHttp.postJson(restClient, "/embeddings", body);

        JsonNode vector = response.path("data").path(0).path("embedding");
        if (!vector.isArray() || vector.isEmpty()) {
            throw new TransientLlmException("LLM provider returned no embedding");
        }
        // A wrong length would fail on insert into vector(N) or silently corrupt cosine similarity.
        // Retrying the same call cannot fix a model/dimension mismatch, so this is permanent.
        if (vector.size() != dimension) {
            throw new PermanentLlmException("Embedding has " + vector.size() + " values but " + dimension
                    + " are expected. Check EMBEDDING_MODEL and EMBEDDING_DIMENSION.");
        }
        float[] result = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            JsonNode value = vector.get(i);
            if (!value.isNumber()) {
                throw new TransientLlmException("LLM provider returned a malformed embedding");
            }
            result[i] = value.floatValue();
        }
        return result;
    }

    @Override
    public int dimension() {
        return dimension;
    }
}
