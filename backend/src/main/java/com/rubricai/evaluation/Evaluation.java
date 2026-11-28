package com.rubricai.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Maps {@code evaluations}. {@code totalAiScore} and validating signals are immutable after creation;
 * teacher overrides update only {@code totalFinalScore}, {@code status}, and review metadata.
 */
@Entity
@Table(name = "evaluations")
public class Evaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "submission_id", nullable = false, updatable = false)
    private UUID submissionId;

    @Column(name = "total_ai_score", nullable = false, updatable = false, precision = 5, scale = 1)
    private BigDecimal totalAiScore;

    @Column(name = "total_final_score", nullable = false, precision = 5, scale = 1)
    private BigDecimal totalFinalScore;

    @Column(nullable = false, precision = 4, scale = 3)
    private BigDecimal confidence;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EvaluationStatus status;

    @Column(name = "llm_ratio", nullable = false, updatable = false, precision = 5, scale = 4)
    private BigDecimal llmRatio;

    @Column(name = "semantic_sim", nullable = false, updatable = false, precision = 5, scale = 4)
    private BigDecimal semanticSim;

    @Column(name = "keyword_cov", updatable = false, precision = 5, scale = 4)
    private BigDecimal keywordCov;

    @Column(name = "llm_self_confidence", nullable = false, updatable = false, precision = 5, scale = 4)
    private BigDecimal llmSelfConfidence;

    @Column(nullable = false, updatable = false, precision = 4, scale = 3)
    private BigDecimal gap;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "review_comment", columnDefinition = "text")
    private String reviewComment;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Evaluation() {
        // required by JPA
    }

    public Evaluation(UUID submissionId,
                      BigDecimal totalAiScore,
                      BigDecimal confidence,
                      EvaluationStatus status,
                      BigDecimal llmRatio,
                      BigDecimal semanticSim,
                      BigDecimal keywordCov,
                      BigDecimal llmSelfConfidence,
                      BigDecimal gap,
                      Instant now) {
        this.submissionId = submissionId;
        this.totalAiScore = totalAiScore;
        this.totalFinalScore = totalAiScore;
        this.confidence = confidence;
        this.status = status;
        this.llmRatio = llmRatio;
        this.semanticSim = semanticSim;
        this.keywordCov = keywordCov;
        this.llmSelfConfidence = llmSelfConfidence;
        this.gap = gap;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSubmissionId() {
        return submissionId;
    }

    public BigDecimal getTotalAiScore() {
        return totalAiScore;
    }

    public BigDecimal getTotalFinalScore() {
        return totalFinalScore;
    }

    public BigDecimal getConfidence() {
        return confidence;
    }

    public EvaluationStatus getStatus() {
        return status;
    }

    public BigDecimal getLlmRatio() {
        return llmRatio;
    }

    public BigDecimal getSemanticSim() {
        return semanticSim;
    }

    public BigDecimal getKeywordCov() {
        return keywordCov;
    }

    public BigDecimal getLlmSelfConfidence() {
        return llmSelfConfidence;
    }

    public BigDecimal getGap() {
        return gap;
    }

    public UUID getReviewedBy() {
        return reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /** Updates teacher-reviewed final score and review state without ever modifying {@code totalAiScore}. */
    public void applyReview(BigDecimal totalFinalScore,
                            UUID teacherId,
                            Instant reviewedAt,
                            String reviewComment) {
        this.totalFinalScore = totalFinalScore;
        this.status = EvaluationStatus.REVIEWED;
        this.reviewedBy = teacherId;
        this.reviewedAt = reviewedAt;
        this.reviewComment = reviewComment;
        this.updatedAt = reviewedAt;
    }

    @Override
    public String toString() {
        return "Evaluation{id=" + id + ", submissionId=" + submissionId + ", status=" + status + "}";
    }
}
