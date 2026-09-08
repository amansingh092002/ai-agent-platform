package com.aiagent.platform.journey.dto;

import com.aiagent.platform.journey.ConditionField;
import com.aiagent.platform.journey.ConditionOperator;
import com.aiagent.platform.journey.JourneyConditionEvaluation;
import java.time.LocalDateTime;
import java.util.UUID;

/** The Journey Execution detail page's condition-evaluation trace (section 44). */
public record JourneyConditionEvaluationResponse(
        UUID id,
        UUID stepId,
        ConditionField conditionField,
        ConditionOperator conditionOperator,
        String conditionValue,
        boolean result,
        UUID nextStepId,
        LocalDateTime createdAt) {

    public static JourneyConditionEvaluationResponse from(JourneyConditionEvaluation evaluation) {
        return new JourneyConditionEvaluationResponse(
                evaluation.getId(), evaluation.getStepId(), evaluation.getConditionField(), evaluation.getConditionOperator(),
                evaluation.getConditionValue(), evaluation.isResult(), evaluation.getNextStepId(), evaluation.getCreatedAt());
    }
}
