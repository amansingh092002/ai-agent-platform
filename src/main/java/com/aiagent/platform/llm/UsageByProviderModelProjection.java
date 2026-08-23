package com.aiagent.platform.llm;

/** Spring Data interface projection for {@link LlmUsageRecordRepository#aggregateByProviderModel}. */
public interface UsageByProviderModelProjection {

    LlmProviderType getProvider();

    String getModel();

    long getTotalRequests();

    long getTotalTokens();
}
