package com.aiagent.platform.llm;

/** Spring Data interface projection for {@link LlmUsageRecordRepository#aggregate}; every field is computed by the database, never in application code. */
public interface UsageAggregateProjection {

    long getTotalRequests();

    long getSuccessfulRequests();

    long getFailedRequests();

    long getTotalInputTokens();

    long getTotalOutputTokens();

    long getTotalTokens();
}
