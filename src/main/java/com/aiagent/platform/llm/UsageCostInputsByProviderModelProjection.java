package com.aiagent.platform.llm;

/** Spring Data interface projection for {@link LlmUsageRecordRepository#aggregateCostInputsByProviderModel} -- separate input/output sums (unlike {@link UsageByProviderModelProjection}'s combined {@code totalTokens}) are what {@link LlmPricingService#estimateCostUsd} actually needs. */
public interface UsageCostInputsByProviderModelProjection {

    LlmProviderType getProvider();

    String getModel();

    long getSumInputTokens();

    long getSumOutputTokens();
}
