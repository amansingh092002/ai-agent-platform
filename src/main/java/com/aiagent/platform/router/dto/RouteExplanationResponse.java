package com.aiagent.platform.router.dto;

import java.math.BigDecimal;
import java.util.List;

public record RouteExplanationResponse(
        String provider,
        String model,
        String tier,
        String reasonCode,
        BigDecimal estimatedCostUsd,
        boolean costEstimated,
        List<String> fallbackCandidates) {
}
