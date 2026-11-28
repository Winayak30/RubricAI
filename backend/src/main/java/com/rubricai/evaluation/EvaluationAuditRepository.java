package com.rubricai.evaluation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationAuditRepository extends JpaRepository<EvaluationAudit, UUID> {

    List<EvaluationAudit> findByEvaluationIdOrderByCreatedAtAscIdAsc(UUID evaluationId);
}
