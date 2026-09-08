package com.aiagent.platform.journey;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JourneyConditionEvaluationRepository extends JpaRepository<JourneyConditionEvaluation, UUID> {

    /** The Journey Execution detail page's condition-evaluation trace (section 44) -- chronological. */
    List<JourneyConditionEvaluation> findByExecutionIdOrderByCreatedAtAsc(UUID executionId);
}
