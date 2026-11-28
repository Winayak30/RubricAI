package com.rubricai.evaluation;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationRepository extends JpaRepository<Evaluation, UUID> {

    boolean existsBySubmissionId(UUID submissionId);

    Optional<Evaluation> findBySubmissionId(UUID submissionId);

    List<Evaluation> findBySubmissionIdIn(Collection<UUID> submissionIds);
}
