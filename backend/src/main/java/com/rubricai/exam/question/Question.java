package com.rubricai.exam.question;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Array;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Maps {@code questions}.
 *
 * <ul>
 *   <li>{@code keywords} is a PostgreSQL {@code text[]} (Hibernate array type).</li>
 *   <li>{@code modelEmbedding} is the pgvector {@code vector(1536)} column, mapped with Hibernate's native
 *       vector support ({@code hibernate-vector}). {@code null} means "not computed yet": the worker
 *       computes it on demand (ST-6).</li>
 * </ul>
 *
 * The embedding is deliberately not in any DTO and not in {@link #toString()}.
 */
@Entity
@Table(name = "questions")
public class Question {

    /** Must equal vector(N) in the V1 migration. A test compares the two. */
    public static final int EMBEDDING_DIMENSION = 1536;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "exam_id", nullable = false, updatable = false)
    private UUID examId;

    @Column(nullable = false, columnDefinition = "text")
    private String text;

    @Column(name = "model_answer", nullable = false, columnDefinition = "text")
    private String modelAnswer;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private List<String> keywords;

    @Column(name = "max_marks", nullable = false, precision = 5, scale = 1)
    private BigDecimal maxMarks;

    @JdbcTypeCode(SqlTypes.VECTOR)
    @Array(length = EMBEDDING_DIMENSION)
    @Column(name = "model_embedding")
    private float[] modelEmbedding;

    @Column(nullable = false)
    private int position;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Question() {
        // required by JPA
    }

    public Question(UUID examId, String text, String modelAnswer, List<String> keywords, BigDecimal maxMarks,
                    float[] modelEmbedding, int position, Instant now) {
        this.examId = examId;
        this.text = text;
        this.modelAnswer = modelAnswer;
        this.keywords = List.copyOf(keywords);
        this.maxMarks = maxMarks;
        this.modelEmbedding = modelEmbedding;
        this.position = position;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Replaces the editable content. The embedding is handled separately (see {@link #setModelEmbedding}). */
    public void edit(String text, String modelAnswer, List<String> keywords, BigDecimal maxMarks, Instant now) {
        this.text = text;
        this.modelAnswer = modelAnswer;
        this.keywords = List.copyOf(keywords);
        this.maxMarks = maxMarks;
        this.updatedAt = now;
    }

    public void setModelEmbedding(float[] modelEmbedding) {
        this.modelEmbedding = modelEmbedding;
    }

    public UUID getId() {
        return id;
    }

    public UUID getExamId() {
        return examId;
    }

    public String getText() {
        return text;
    }

    public String getModelAnswer() {
        return modelAnswer;
    }

    public List<String> getKeywords() {
        return keywords;
    }

    public BigDecimal getMaxMarks() {
        return maxMarks;
    }

    public float[] getModelEmbedding() {
        return modelEmbedding;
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

    /** Only the id: the question text, answer key and embedding must never reach a log line. */
    @Override
    public String toString() {
        return "Question{id=" + id + "}";
    }
}
