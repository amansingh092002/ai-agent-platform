package com.aiagent.platform.analytics.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Per-agent comparison (section 15) -- every rate uses a normalized denominator (never a raw count ranking), and {@link #aiHandledPercentage} is {@code null} when {@link #conversations} is zero rather than a misleading 0%/100%. */
public record AgentBreakdownResponse(
        UUID agentId,
        long conversations,
        long leadsCreated,
        long qualifiedLeads,
        long appointmentsBooked,
        long humanHandoffs,
        Double aiHandledPercentage,
        BigDecimal aiCostUsd,
        boolean costEstimated) {
}
