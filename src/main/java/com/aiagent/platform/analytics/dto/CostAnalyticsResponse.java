package com.aiagent.platform.analytics.dto;

import java.math.BigDecimal;

/** Section 12's "cost vs. outcome" -- {@link #costPerQualifiedLead}/{@link #costPerAppointment} are {@code null} (never a divide-by-zero or a misleading ratio) when their denominator is zero, per the phase's own explicit requirement. Channel-level cost is deliberately not exposed -- see {@code ChannelBreakdownResponse}'s Javadoc. */
public record CostAnalyticsResponse(
        BigDecimal aiCostUsd,
        boolean costEstimated,
        long qualifiedLeads,
        long appointmentsBooked,
        BigDecimal costPerQualifiedLead,
        BigDecimal costPerAppointment) {
}
