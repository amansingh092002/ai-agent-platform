package com.aiagent.platform.evaluation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationDatasetRepository extends JpaRepository<EvaluationDataset, UUID> {

    List<EvaluationDataset> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    /** Scoped by organizationId too, not just id -- a cross-tenant datasetId must be indistinguishable from a nonexistent one. */
    Optional<EvaluationDataset> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
