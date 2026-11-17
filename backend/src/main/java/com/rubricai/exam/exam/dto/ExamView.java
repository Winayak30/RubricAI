package com.rubricai.exam.exam.dto;

/** Marker for the two shapes an exam can take in a response: full (teacher) or public (student). */
public sealed interface ExamView permits ExamResponse, ExamPublicResponse {
}
