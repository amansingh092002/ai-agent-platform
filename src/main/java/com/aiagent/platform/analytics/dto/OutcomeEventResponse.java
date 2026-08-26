package com.aiagent.platform.analytics.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * One outcome event, for drill-down (section 26). Deliberately carries no customer PII (name,
 * email, phone, transcript) -- see {@code OutcomeEvent}'s own Javadoc; a caller wanting the
 * underlying business record's own details follows {@link #sourceType}/{@link #sourceId} to the
 * organization-scoped Lead/Appointment API, which already enforces the same permission the
 * caller already had to have to see this response.
 *
 * <p>{@link #traceId} is a BEST-EFFORT link (section 20) -- the most recent {@code AgentTrace}
 * for the same conversation at or before {@link #occurredAt} -- never a guarantee of exact
 * causal correspondence when a conversation had many rapid turns; {@code null} when no trace
 * could be found.
 */
public record OutcomeEventResponse(
        UUID id,
        UUID agentId,
        UUID conversationId,
        String channel,
        String outcomeType,
        String outcomeStatus,
        String sourceType,
        UUID sourceId,
        Instant occurredAt,
        UUID traceId) {
}
