package com.rubricai.llm.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.rubricai.common.config.LlmProperties;
import com.rubricai.llm.LlmClient;
import com.rubricai.llm.LlmRequest;
import com.rubricai.llm.LlmResult;
import com.rubricai.llm.TransientLlmException;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Calls an OpenAI-compatible {@code POST {base}/chat/completions}. Sends only the system and user
 * prompt (the {@code EvaluationContext} is for the mock). Returns the message content as is: parsing
 * and validating the JSON is {@code LlmResponseValidator}'s job (ST-6).
 *
 * <p>Note for the prompt builder (ST-6): with {@code response_format=json_object} the provider requires
 * the word "JSON" to appear in the messages.
 */
@Component
@Profile("!mock")
public class OpenAiLlmClient implements LlmClient {

    private final RestClient restClient;
    private final String model;

    public OpenAiLlmClient(@Qualifier("openAiRestClient") RestClient restClient, LlmProperties properties) {
        this.restClient = restClient;
        this.model = properties.model();
    }

    @Override
    public LlmResult evaluate(LlmRequest request) {
        Map<String, Object> body = Map.of(
                "model", String.valueOf(model),
                // Temperature 0 for the most repeatable grading the provider offers.
                "temperature", 0,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", request.systemPrompt()),
                        Map.of("role", "user", "content", request.userPrompt())));

        JsonNode response = OpenAiHttp.postJson(restClient, "/chat/completions", body);

        JsonNode content = response.path("choices").path(0).path("message").path("content");
        if (!content.isTextual() || content.asText().isBlank()) {
            // For example a refusal or a cut-off answer. A new call may well succeed.
            throw new TransientLlmException("LLM provider returned no message content");
        }
        return new LlmResult(content.asText());
    }
}
