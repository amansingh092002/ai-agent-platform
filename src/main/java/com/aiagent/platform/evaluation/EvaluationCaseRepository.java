package com.aiagent.platform.evaluation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationCaseRepository extends JpaRepository<EvaluationCase, UUID> {

    List<EvaluationCase> findByDatasetIdOrderByCreatedAtAsc(UUID datasetId);

    List<EvaluationCase> findByDatasetIdAndEnabledTrueOrderByCreatedAtAsc(UUID datasetId);

    /** Never trusted alone -- callers must first resolve the parent {@link EvaluationDataset} via an organizationId-scoped lookup. */
    Optional<EvaluationCase> findByIdAndDatasetId(UUID id, UUID datasetId);
}
