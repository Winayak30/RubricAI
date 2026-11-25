package com.rubricai.submission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Maps the {@code submissions} table from Flyway V2.
 *
 * <p>Student answers to exam questions. Created once with status {@code PENDING} and never edited directly
 * by callers. The worker transitions it through the evaluation lifecycle (ST-5 and ST-6).
 */
@Entity
@Table(name = "submissions")
public class Submission {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "question_id", nullable = false, updatable = false)
    private UUID questionId;

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "answer_text", nullable = false, columnDefinition = "text")
    private String answerText;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SubmissionStatus status;

    @Column(name = "injection_flag", nullable = false)
    private boolean injectionFlag;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Submission() {
        // required by JPA
    }

    public Submission(UUID questionId, UUID studentId, String answerText, String idempotencyKey, Instant now) {
        this.questionId = questionId;
        this.studentId = studentId;
        this.answerText = answerText;
        this.idempotencyKey = idempotencyKey;
        this.status = SubmissionStatus.PENDING;
        this.injectionFlag = false;
        this.attempts = 0;
        this.publishedAt = null;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getQuestionId() {
        return questionId;
    }

    public UUID getStudentId() {
        return studentId;
    }

    public String getAnswerText() {
        return answerText;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public SubmissionStatus getStatus() {
        return status;
    }

    public boolean isInjectionFlag() {
        return injectionFlag;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public String toString() {
        return "Submission{id=" + id + ", questionId=" + questionId + ", studentId=" + studentId + ", status=" + status + "}";
    }
}
