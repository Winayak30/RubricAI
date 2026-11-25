package com.rubricai.submission;

import java.time.Instant;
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

    Optional<Submission> findByStudentIdAndIdempotencyKey(UUID studentId, String idempotencyKey);

    Page<Submission> findByStudentId(UUID studentId, Pageable pageable);

    boolean existsByQuestionId(UUID questionId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM submissions s JOIN questions q ON s.question_id = q.id WHERE q.exam_id = :examId)", nativeQuery = true)
    boolean existsForExam(@Param("examId") UUID examId);

    @Query("SELECT s FROM Submission s WHERE s.status = com.rubricai.submission.SubmissionStatus.PENDING AND s.publishedAt IS NULL AND s.createdAt <= :cutoff ORDER BY s.createdAt ASC")
    List<Submission> findPendingUnpublished(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query("UPDATE Submission s SET s.publishedAt = :publishedAt, s.updatedAt = :publishedAt WHERE s.id = :id AND s.publishedAt IS NULL")
    int markPublished(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);
}
