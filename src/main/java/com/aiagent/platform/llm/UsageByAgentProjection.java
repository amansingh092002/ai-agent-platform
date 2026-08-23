package com.aiagent.platform.llm;

import java.util.UUID;

/** Spring Data interface projection for {@link LlmUsageRecordRepository#aggregateByAgent}. */
public interface UsageByAgentProjection {

    UUID getAgentId();

    long getTotalRequests();

    long getTotalTokens();
}
