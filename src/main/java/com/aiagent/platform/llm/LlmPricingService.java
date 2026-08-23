package com.aiagent.platform.llm;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Estimates the cost of a completion, kept fully decoupled from the usage-tracking/quota
 * system: {@code LlmUsageGuard} and {@code LlmUsageRecord} operate purely on token/request
 * counts and never call this. Pricing data itself is deliberately NOT persisted anywhere yet
 * (per the current phase's scope) -- this interface exists so a future phase can introduce
 * real, configurable pricing (a table, a config file, a remote pricing API) without touching
 * the usage/quota system at all.
 */
public interface LlmPricingService {

    /** Empty when no pricing is known for this provider/model combination. */
    Optional<BigDecimal> estimateCostUsd(LlmProviderType provider, String model, int inputTokens, int outputTokens);
}
