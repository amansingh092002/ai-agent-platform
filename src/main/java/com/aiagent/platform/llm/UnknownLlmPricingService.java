package com.aiagent.platform.llm;

import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Placeholder {@link LlmPricingService}: no pricing data exists yet, so every estimate is empty. Replace with a real implementation once pricing is introduced. */
@Service
public class UnknownLlmPricingService implements LlmPricingService {

    @Override
    public Optional<BigDecimal> estimateCostUsd(LlmProviderType provider, String model, int inputTokens, int outputTokens) {
        return Optional.empty();
    }
}
