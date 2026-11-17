package com.rubricai.llm;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The structured inputs behind a prompt. <strong>Only the mock client reads this</strong>: the real
 * client sends just the two prompt strings. It exists so the mock can produce a plausible, rubric
 * shaped answer without parsing the prompt text.
 */
public record EvaluationContext(String questionText, List<Criterion> criteria, String answerText) {

    public EvaluationContext {
        Objects.requireNonNull(questionText, "questionText");
        Objects.requireNonNull(criteria, "criteria");
        Objects.requireNonNull(answerText, "answerText");
        criteria = List.copyOf(criteria);
    }

    /** One rubric criterion as the model sees it. */
    public record Criterion(UUID id, String description, BigDecimal maxMarks) {

        public Criterion {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(maxMarks, "maxMarks");
            if (maxMarks.signum() <= 0) {
                throw new IllegalArgumentException("maxMarks must be positive");
            }
        }
    }

    /** The answer is student data and must not reach logs, so the default record output is replaced. */
    @Override
    public String toString() {
        return "EvaluationContext[criteria=" + criteria.size() + ", content redacted]";
    }
}
