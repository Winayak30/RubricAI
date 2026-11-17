package com.rubricai.llm.openai;

import com.rubricai.common.config.LlmProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Refuses to start the real clients without credentials and model names, so a missing key is a clear
 * startup error and not a 401 on the first student submission.
 *
 * <p>Skipped under {@code mock} (no key needed) and {@code test} (tests never call a provider). Blank
 * model names are checked as well, because an empty {@code LLM_MODEL=} line in {@code .env} overrides
 * any default.
 *
 * <p>The messages name the variable only. They never print a configured value.
 */
@Component
@Profile("!mock & !test")
class LlmStartupCheck {

    /** The one supported value: any OpenAI-compatible endpoint, chosen with LLM_BASE_URL. */
    static final String SUPPORTED_PROVIDER = "openai";

    LlmStartupCheck(LlmProperties properties) {
        if (properties.provider() == null || !SUPPORTED_PROVIDER.equalsIgnoreCase(properties.provider().strip())) {
            // Fail loudly: silently ignoring LLM_PROVIDER=something-else would send traffic to the wrong API.
            throw new IllegalStateException("LLM_PROVIDER must be '" + SUPPORTED_PROVIDER
                    + "' (any OpenAI-compatible API; set LLM_BASE_URL for other hosts).");
        }
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new IllegalStateException(
                    "LLM_API_KEY is not set. Provide it (see .env.example) or run with the 'mock' profile.");
        }
        if (properties.model() == null || properties.model().isBlank()) {
            throw new IllegalStateException("LLM_MODEL is not set (see .env.example).");
        }
        if (properties.embeddingModel() == null || properties.embeddingModel().isBlank()) {
            throw new IllegalStateException("EMBEDDING_MODEL is not set (see .env.example).");
        }
    }
}
