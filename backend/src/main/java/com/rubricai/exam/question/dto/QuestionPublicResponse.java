package com.rubricai.exam.question.dto;

import com.rubricai.exam.question.Question;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Student view: exactly id, text and maxMarks. Adding a field here is a deliberate decision, because
 * the answer key (model answer, keywords, embedding) must never be reachable by a student.
 */
public record QuestionPublicResponse(UUID id, String text, BigDecimal maxMarks) implements QuestionView {

    public static QuestionPublicResponse from(Question q) {
        return new QuestionPublicResponse(q.getId(), q.getText(), q.getMaxMarks());
    }
}
