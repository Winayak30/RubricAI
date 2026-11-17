package com.rubricai.exam.rubric;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Maps {@code rubric_criteria}: one scored aspect of a question's model answer. */
@Entity
@Table(name = "rubric_criteria")
public class RubricCriterion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "question_id", nullable = false, updatable = false)
    private UUID questionId;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Column(name = "max_marks", nullable = false, precision = 5, scale = 1)
    private BigDecimal maxMarks;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RubricCriterion() {
        // required by JPA
    }

    public RubricCriterion(UUID questionId, String description, BigDecimal maxMarks, int position, Instant now) {
        this.questionId = questionId;
        this.description = description;
        this.maxMarks = maxMarks;
        this.position = position;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void edit(String description, BigDecimal maxMarks, Instant now) {
        this.description = description;
        this.maxMarks = maxMarks;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getQuestionId() {
        return questionId;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getMaxMarks() {
        return maxMarks;
    }

    public int getPosition() {
        return position;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
