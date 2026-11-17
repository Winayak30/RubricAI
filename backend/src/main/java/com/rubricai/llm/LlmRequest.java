package com.rubricai.llm;

import java.util.Objects;

/**
 * One evaluation call. The real client sends {@code systemPrompt} and {@code userPrompt} and ignores
 * {@code context}; the mock client reads only {@code context}.
 */
public record LlmRequest(String systemPrompt, String userPrompt, EvaluationContext context) {

    public LlmRequest {
        Objects.requireNonNull(systemPrompt, "systemPrompt");
        Objects.requireNonNull(userPrompt, "userPrompt");
        Objects.requireNonNull(context, "context");
    }

    /** The prompts contain the student's answer, so they must never be printed by accident. */
    @Override
    public String toString() {
        return "LlmRequest[content redacted]";
    }
}
