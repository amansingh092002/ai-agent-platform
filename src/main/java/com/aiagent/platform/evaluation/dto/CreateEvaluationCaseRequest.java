package com.aiagent.platform.evaluation.dto;

import com.aiagent.platform.router.ModelTier;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreateEvaluationCaseRequest(
        @NotBlank @Size(max = 4000) String input,
        String expectedTool,
        String forbidTool,
        String expectedAnswerHints,
        String forbiddenAnswerHints,
        Long maxLatencyMs,
        Integer maxTotalTokens,
        BigDecimal maxEstimatedCostUsd,
        boolean requireApproval,
        ModelTier expectedModelTier) {
}
