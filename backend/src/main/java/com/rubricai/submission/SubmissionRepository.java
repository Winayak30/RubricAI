package com.rubricai.submission;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubmissionRepository extends JpaRepository<Submission, UUID> {

    interface ExamSubmissionCount {
        UUID getExamId();
        long getTotal();
    }

    Optional<Submission> findByStudentIdAndIdempotencyKey(UUID studentId, String idempotencyKey);

    Page<Submission> findByStudentId(UUID studentId, Pageable pageable);

    boolean existsByQuestionId(UUID questionId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM submissions s JOIN questions q ON s.question_id = q.id WHERE q.exam_id = :examId)", nativeQuery = true)
    boolean existsForExam(@Param("examId") UUID examId);

    @Query(value = "SELECT q.exam_id AS examId, COUNT(s.id) AS total "
            + "FROM submissions s JOIN questions q ON s.question_id = q.id "
            + "WHERE q.exam_id IN (:examIds) GROUP BY q.exam_id", nativeQuery = true)
    List<ExamSubmissionCount> countByExamIds(@Param("examIds") Collection<UUID> examIds);

    @Query("SELECT s FROM Submission s WHERE s.status = com.rubricai.submission.SubmissionStatus.PENDING AND s.publishedAt IS NULL AND s.createdAt <= :cutoff ORDER BY s.createdAt ASC")
    List<Submission> findPendingUnpublished(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query("UPDATE Submission s SET s.publishedAt = :publishedAt, s.updatedAt = :publishedAt WHERE s.id = :id AND s.publishedAt IS NULL")
    int markPublished(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);

    @Query("SELECT s.status FROM Submission s WHERE s.id = :id")
    Optional<SubmissionStatus> findStatusById(@Param("id") UUID id);

    @Query("SELECT new com.rubricai.submission.SubmissionWorkItem(s.id, s.questionId, s.answerText, s.status) "
            + "FROM Submission s WHERE s.id = :id")
    Optional<SubmissionWorkItem> findWorkItemById(@Param("id") UUID id);

    @Modifying
    @Query("UPDATE Submission s SET s.injectionFlag = true, s.updatedAt = :now WHERE s.id = :id")
    int markInjectionFlagged(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE Submission s SET s.status = com.rubricai.submission.SubmissionStatus.PROCESSING, "
            + "s.attempts = :attempts, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status IN (com.rubricai.submission.SubmissionStatus.PENDING, com.rubricai.submission.SubmissionStatus.PROCESSING)")
    int markProcessing(@Param("id") UUID id, @Param("attempts") int attempts, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE Submission s SET s.status = com.rubricai.submission.SubmissionStatus.DONE, "
            + "s.failureReason = null, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status = com.rubricai.submission.SubmissionStatus.PROCESSING")
    int markDone(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE Submission s SET s.failureReason = :failureReason, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status IN (com.rubricai.submission.SubmissionStatus.PENDING, com.rubricai.submission.SubmissionStatus.PROCESSING)")
    int recordFailureReason(@Param("id") UUID id, @Param("failureReason") String failureReason, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE Submission s SET s.status = com.rubricai.submission.SubmissionStatus.FAILED, "
            + "s.failureReason = :failureReason, s.updatedAt = :now "
            + "WHERE s.id = :id AND s.status IN (com.rubricai.submission.SubmissionStatus.PENDING, com.rubricai.submission.SubmissionStatus.PROCESSING)")
    int markFailed(@Param("id") UUID id, @Param("failureReason") String failureReason, @Param("now") Instant now);
}
