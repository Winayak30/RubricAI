package com.rubricai.evaluation;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CriterionScoreRepository extends JpaRepository<CriterionScore, UUID> {

    List<CriterionScore> findByEvaluationId(UUID evaluationId);

    List<CriterionScore> findByEvaluationIdIn(Collection<UUID> evaluationIds);
}
