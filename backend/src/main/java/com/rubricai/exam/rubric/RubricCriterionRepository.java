package com.rubricai.exam.rubric;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RubricCriterionRepository extends JpaRepository<RubricCriterion, UUID> {

    /** Question id and the sum of its criteria marks. */
    record MarksTotal(UUID questionId, BigDecimal total) {
    }

    Page<RubricCriterion> findByQuestionId(UUID questionId, Pageable pageable);

    List<RubricCriterion> findByQuestionIdOrderByPositionAscIdAsc(UUID questionId);

    Optional<RubricCriterion> findByIdAndQuestionId(UUID id, UUID questionId);

    /** Highest position among the question's criteria, or 0 when it has none. */
    @Query("select coalesce(max(c.position), 0) from RubricCriterion c where c.questionId = :questionId")
    int maxPosition(@Param("questionId") UUID questionId);

    /** Sum of criteria marks, {@code null} when the question has no criteria. */
    @Query("select sum(c.maxMarks) from RubricCriterion c where c.questionId = :questionId")
    BigDecimal sumMarks(@Param("questionId") UUID questionId);

    /** The largest single criterion, {@code null} when there are none. */
    @Query("select max(c.maxMarks) from RubricCriterion c where c.questionId = :questionId")
    BigDecimal largestMarks(@Param("questionId") UUID questionId);

    /** One grouped query for a whole page of questions (avoids one query per question). */
    @Query("select new com.rubricai.exam.rubric.RubricCriterionRepository$MarksTotal(c.questionId, sum(c.maxMarks)) "
            + "from RubricCriterion c where c.questionId in :questionIds group by c.questionId")
    List<MarksTotal> sumMarksByQuestion(@Param("questionIds") Collection<UUID> questionIds);
}
