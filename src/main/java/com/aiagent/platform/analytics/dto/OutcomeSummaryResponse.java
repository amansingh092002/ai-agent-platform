package com.aiagent.platform.analytics.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Core business-outcome metrics for one organization/date-range/optional-agent-or-channel filter
 * (section 10). Every rate/ratio field is {@code null} (never zero or a fabricated value) when
 * its denominator is zero or its underlying data isn't available -- see the class's own README
 * documentation on exactly which section-10 metrics are NOT computed in V1 (feedback collected,
 * resolution rate, average time to resolution) because no trusted domain source exists for them
 * yet.
 *
 * <p>{@link #estimatedBusinessValue} is {@code null} unless the organization has explicitly
 * configured at least one per-outcome value (see {@code OrganizationOutcomeValueConfig}); when
 * non-null, {@link #estimatedBusinessValueLabel} is ALWAYS the literal string {@code "Estimated
 * value influenced"} -- never anything implying actual revenue (section 11's mandatory
 * distinction).
 */
public record OutcomeSummaryResponse(
        Instant rangeFrom,
        Instant rangeTo,
        long totalConversations,
        long uniqueCustomers,
        long leadsCreated,
        long qualifiedLeads,
        long appointmentsBooked,
        long appointmentsCompleted,
        long appointmentsCanceled,
        long humanHandoffs,
        long callsCompleted,
        long emailsSent,
        long crmSynced,
        Double leadConversionRate,
        Double appointmentConversionRate,
        Double aiHandledPercentage,
        Double averageResponseLatencyMs,
        BigDecimal aiCostUsd,
        boolean costEstimated,
        BigDecimal costPerQualifiedLead,
        BigDecimal costPerAppointment,
        BigDecimal estimatedBusinessValue,
        String estimatedBusinessValueLabel,
        String currency) {
}
