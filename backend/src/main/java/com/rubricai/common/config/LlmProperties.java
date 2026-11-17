package com.rubricai.common.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings for the real (OpenAI-compatible) LLM clients, and the embedding size shared with the mock.
 *
 * <p>Whether {@code provider}, {@code apiKey} and the model names are usable is checked by
 * {@code LlmStartupCheck}, which is skipped under the {@code mock} and {@code test} profiles, so they
 * are not bean-validation rules here.
 *
 * @param embeddingDimension must equal the {@code vector(N)} size in the Flyway migration (1536 in V1);
 *                           the mock embedding client uses it too
 */
@Validated
@ConfigurationProperties(prefix = "rubricai.llm")
public record LlmProperties(
        String provider,
        @NotBlank(message = "LLM_BASE_URL must not be blank")
        String baseUrl,
        String apiKey,
        String model,
        String embeddingModel,
        @Min(value = 1, message = "EMBEDDING_DIMENSION must be at least 1")
        int embeddingDimension,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout) {

    public LlmProperties {
        // "https://host/v1/" and "https://host/v1" must behave the same when a path is appended.
        if (baseUrl != null) {
            baseUrl = baseUrl.strip().replaceAll("/+$", "");
        }
    }

    /** The generated record output would print the API key, which must never reach a log. */
    @Override
    public String toString() {
        return "LlmProperties[provider=" + provider + ", baseUrl=" + baseUrl
                + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "<unset>" : "<redacted>")
                + ", model=" + model + ", embeddingModel=" + embeddingModel
                + ", embeddingDimension=" + embeddingDimension + "]";
    }
}
