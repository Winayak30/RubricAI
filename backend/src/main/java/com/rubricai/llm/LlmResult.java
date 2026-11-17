package com.rubricai.llm;

import java.util.Objects;

/**
 * What the model returned, untouched. The client does <strong>not</strong> parse or validate it:
 * JSON parsing, schema checks and the repair retry belong to {@code LlmResponseValidator} (ST-6).
 */
public record LlmResult(String rawOutput) {

    public LlmResult {
        Objects.requireNonNull(rawOutput, "rawOutput");
    }

    /** The output quotes the student's answer, so it is kept out of logs. */
    @Override
    public String toString() {
        return "LlmResult[rawOutput redacted, length=" + rawOutput.length() + "]";
    }
}
