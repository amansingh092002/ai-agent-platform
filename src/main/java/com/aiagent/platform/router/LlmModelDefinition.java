package com.aiagent.platform.router;

import com.aiagent.platform.llm.LlmProviderType;

/**
 * One entry in the centralized, provider-neutral model catalog (see {@code ModelCatalogProperties}
 * / {@code app.llm.models.catalog} in {@code application.yaml}) -- the ONLY place model
 * capability/tier metadata lives; nothing in this codebase hardcodes a model id or its
 * capabilities in an {@code if (model.equals("..."))} check (see the phase's own explicit
 * requirement).
 *
 * <p>Deliberately carries NO pricing fields -- cost estimation reuses the existing {@code
 * LlmPricingService}/{@code UnknownLlmPricingService} exclusively (see {@code ModelRouter}'s
 * Javadoc), never a second, duplicated pricing table.
 */
public record LlmModelDefinition(
        LlmProviderType provider,
        String modelId,
        String displayName,
        ModelTier tier,
        boolean supportsToolCalling,
        boolean supportsStreaming,
        int contextWindowTokens,
        boolean enabled) {

    public boolean matches(LlmProviderType provider, String modelId) {
        return this.provider == provider && this.modelId.equals(modelId);
    }
}
