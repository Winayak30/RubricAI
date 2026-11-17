package com.rubricai.exam.question;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface QuestionRepository extends JpaRepository<Question, UUID> {

    Page<Question> findByExamId(UUID examId, Pageable pageable);

    /** Highest position in the exam, or 0 when it has no questions yet. */
    @Query("select coalesce(max(q.position), 0) from Question q where q.examId = :examId")
    int maxPosition(@Param("examId") UUID examId);

    /** {@code SELECT ... FOR UPDATE}: serialises edits to one question and its criteria (position numbering, lock checks). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Question q where q.id = :id")
    Optional<Question> lockById(@Param("id") UUID id);
}
