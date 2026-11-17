package com.rubricai.exam.question.dto;

/** The two shapes a question can take in a response: full (owning teacher) or public (student). */
public sealed interface QuestionView permits QuestionResponse, QuestionPublicResponse {
}
