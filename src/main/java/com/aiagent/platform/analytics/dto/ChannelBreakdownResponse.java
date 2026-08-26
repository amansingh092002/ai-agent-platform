package com.aiagent.platform.analytics.dto;

/** {@code channel="UNKNOWN"} groups outcome events whose conversation channel could not be resolved (section 13's "mark attribution as unknown, do not guess") -- {@link #conversations} is always 0 for that bucket, since every {@code Conversation} row itself always has a known channel. AI cost is deliberately NOT broken down here -- see the README's "channel-level cost is not available in V1" limitation ({@code LlmUsageRecord} has no channel column). */
public record ChannelBreakdownResponse(
        String channel,
        long conversations,
        long leadsCreated,
        long qualifiedLeads,
        long appointmentsBooked,
        long humanHandoffs,
        long callsCompleted) {
}
