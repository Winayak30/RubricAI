package com.rubricai.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Append-only audit log for teacher overrides and confirmations ({@code evaluation_audit} in V3).
 */
@Entity
@Table(name = "evaluation_audit")
public class EvaluationAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "evaluation_id", nullable = false, updatable = false)
    private UUID evaluationId;

    @Column(name = "criterion_id", updatable = false)
    private UUID criterionId;

    @Column(name = "teacher_id", nullable = false, updatable = false)
    private UUID teacherId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private AuditAction action;

    @Column(name = "old_final_score", nullable = false, updatable = false, precision = 5, scale = 1)
    private BigDecimal oldFinalScore;

    @Column(name = "new_final_score", nullable = false, updatable = false, precision = 5, scale = 1)
    private BigDecimal newFinalScore;

    @Column(columnDefinition = "text", updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected EvaluationAudit() {
        // required by JPA
    }

    public EvaluationAudit(UUID evaluationId,
                           UUID criterionId,
                           UUID teacherId,
                           AuditAction action,
                           BigDecimal oldFinalScore,
                           BigDecimal newFinalScore,
                           String reason,
                           Instant createdAt) {
        this.evaluationId = evaluationId;
        this.criterionId = criterionId;
        this.teacherId = teacherId;
        this.action = action;
        this.oldFinalScore = oldFinalScore;
        this.newFinalScore = newFinalScore;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEvaluationId() {
        return evaluationId;
    }

    public UUID getCriterionId() {
        return criterionId;
    }

    public UUID getTeacherId() {
        return teacherId;
    }

    public AuditAction getAction() {
        return action;
    }

    public BigDecimal getOldFinalScore() {
        return oldFinalScore;
    }

    public BigDecimal getNewFinalScore() {
        return newFinalScore;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
