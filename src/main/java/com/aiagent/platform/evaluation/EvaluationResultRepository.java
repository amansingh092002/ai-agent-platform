package com.aiagent.platform.evaluation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationResultRepository extends JpaRepository<EvaluationResult, UUID> {

    List<EvaluationResult> findByRunIdOrderByCreatedAtAsc(UUID runId);

    /** Never trusted alone -- callers must first resolve the parent {@link EvaluationRun} via an organizationId-scoped lookup (see {@code EvaluationService}). */
    Optional<EvaluationResult> findByIdAndRunId(UUID id, UUID runId);
}
