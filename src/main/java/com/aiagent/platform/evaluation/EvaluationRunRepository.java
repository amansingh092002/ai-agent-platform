package com.aiagent.platform.evaluation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationRunRepository extends JpaRepository<EvaluationRun, UUID> {

    List<EvaluationRun> findByOrganizationIdOrderByStartedAtDesc(UUID organizationId);

    List<EvaluationRun> findByDatasetIdOrderByStartedAtDesc(UUID datasetId);

    /** Scoped by organizationId too, not just id -- a cross-tenant runId must be indistinguishable from a nonexistent one. */
    Optional<EvaluationRun> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
