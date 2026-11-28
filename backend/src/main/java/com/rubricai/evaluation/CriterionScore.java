package com.rubricai.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Maps {@code criterion_scores}. {@code aiScore} has no setter and is immutable after creation.
 */
@Entity
@Table(name = "criterion_scores")
public class CriterionScore {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "evaluation_id", nullable = false, updatable = false)
    private UUID evaluationId;

    @Column(name = "criterion_id", nullable = false, updatable = false)
    private UUID criterionId;

    @Column(name = "ai_score", nullable = false, updatable = false, precision = 5, scale = 1)
    private BigDecimal aiScore;

    @Column(name = "final_score", nullable = false, precision = 5, scale = 1)
    private BigDecimal finalScore;

    @Column(nullable = false, columnDefinition = "text")
    private String justification;

    @Column(columnDefinition = "text")
    private String evidence;

    protected CriterionScore() {
        // required by JPA
    }

    public CriterionScore(UUID evaluationId,
                          UUID criterionId,
                          BigDecimal aiScore,
                          String justification,
                          String evidence) {
        this.evaluationId = evaluationId;
        this.criterionId = criterionId;
        this.aiScore = aiScore;
        this.finalScore = aiScore;
        this.justification = justification;
        this.evidence = evidence;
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

    public BigDecimal getAiScore() {
        return aiScore;
    }

    public BigDecimal getFinalScore() {
        return finalScore;
    }

    public String getJustification() {
        return justification;
    }

    public String getEvidence() {
        return evidence;
    }

    /** Updates teacher-overridden {@code finalScore} without ever modifying {@code aiScore}. */
    public void overrideFinalScore(BigDecimal finalScore) {
        this.finalScore = finalScore;
    }

    @Override
    public String toString() {
        return "CriterionScore{id=" + id + ", evaluationId=" + evaluationId + ", criterionId=" + criterionId + "}";
    }
}
