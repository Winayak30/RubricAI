package com.rubricai.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EvaluationRepository extends JpaRepository<Evaluation, UUID> {

    interface ReviewQueueRow {
        UUID getEvaluationId();
        UUID getSubmissionId();
        UUID getExamId();
        String getExamTitle();
        UUID getQuestionId();
        String getQuestionText();
        BigDecimal getMaxMarks();
        String getStudentEmail();
        BigDecimal getTotalAiScore();
        BigDecimal getTotalFinalScore();
        BigDecimal getConfidence();
        BigDecimal getGap();
        boolean isInjectionFlag();
        Instant getCreatedAt();
    }

    boolean existsBySubmissionId(UUID submissionId);

    Optional<Evaluation> findBySubmissionId(UUID submissionId);

    List<Evaluation> findBySubmissionIdIn(Collection<UUID> submissionIds);

    @Query("""
            SELECT e.id AS evaluationId,
                   s.id AS submissionId,
                   ex.id AS examId,
                   ex.title AS examTitle,
                   q.id AS questionId,
                   q.text AS questionText,
                   q.maxMarks AS maxMarks,
                   u.email AS studentEmail,
                   e.totalAiScore AS totalAiScore,
                   e.totalFinalScore AS totalFinalScore,
                   e.confidence AS confidence,
                   e.gap AS gap,
                   s.injectionFlag AS injectionFlag,
                   e.createdAt AS createdAt
            FROM Evaluation e
            JOIN Submission s ON s.id = e.submissionId
            JOIN Question q ON q.id = s.questionId
            JOIN Exam ex ON ex.id = q.examId
            JOIN User u ON u.id = s.studentId
            WHERE ex.teacherId = :teacherId
              AND e.status = com.rubricai.evaluation.EvaluationStatus.NEEDS_REVIEW
            ORDER BY e.confidence ASC, e.createdAt ASC, e.id ASC
            """)
    Page<ReviewQueueRow> findReviewQueueByTeacher(@Param("teacherId") UUID teacherId, Pageable pageable);

    @Query("""
            SELECT e.id AS evaluationId,
                   s.id AS submissionId,
                   ex.id AS examId,
                   ex.title AS examTitle,
                   q.id AS questionId,
                   q.text AS questionText,
                   q.maxMarks AS maxMarks,
                   u.email AS studentEmail,
                   e.totalAiScore AS totalAiScore,
                   e.totalFinalScore AS totalFinalScore,
                   e.confidence AS confidence,
                   e.gap AS gap,
                   s.injectionFlag AS injectionFlag,
                   e.createdAt AS createdAt
            FROM Evaluation e
            JOIN Submission s ON s.id = e.submissionId
            JOIN Question q ON q.id = s.questionId
            JOIN Exam ex ON ex.id = q.examId
            JOIN User u ON u.id = s.studentId
            WHERE ex.teacherId = :teacherId
              AND ex.id = :examId
              AND e.status = com.rubricai.evaluation.EvaluationStatus.NEEDS_REVIEW
            ORDER BY e.confidence ASC, e.createdAt ASC, e.id ASC
            """)
    Page<ReviewQueueRow> findReviewQueueByTeacherAndExam(@Param("teacherId") UUID teacherId,
                                                         @Param("examId") UUID examId,
                                                         Pageable pageable);
}
