package com.aiagent.platform.router;

import com.aiagent.platform.llm.LlmProviderType;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The centralized model capability registry (see the phase's own "create a centralized capability
 * registry" requirement) -- an in-memory, read-only view over {@link ModelCatalogProperties},
 * loaded once at startup. Every capability-aware routing decision (tool-calling support,
 * streaming support, context window) is validated here, in ONE place, never re-implemented
 * per-caller.
 */
@Component
public class ModelCatalog {

    private final ModelCatalogProperties properties;

    public ModelCatalog(ModelCatalogProperties properties) {
        this.properties = properties;
    }

    public List<LlmModelDefinition> all() {
        return properties.getCatalog();
    }

    public Optional<LlmModelDefinition> find(LlmProviderType provider, String modelId) {
        return properties.getCatalog().stream().filter(def -> def.matches(provider, modelId)).findFirst();
    }

    /** Never returns a disabled model, regardless of the requirement filters below. */
    public List<LlmModelDefinition> findCompatible(ModelTier tier, boolean requireToolCalling, boolean requireStreaming, int minContextWindowTokens) {
        return properties.getCatalog().stream()
                .filter(LlmModelDefinition::enabled)
                .filter(def -> def.tier() == tier)
                .filter(def -> !requireToolCalling || def.supportsToolCalling())
                .filter(def -> !requireStreaming || def.supportsStreaming())
                .filter(def -> def.contextWindowTokens() >= minContextWindowTokens)
                .toList();
    }

    /** Same as {@link #findCompatible} but additionally prefers (sorts first) any model matching {@code preferredProvider} -- used to keep routing within the agent's own configured provider family whenever a compatible option exists there, minimizing provider fallback (see {@code ModelRoutingPolicy}'s Javadoc). */
    public List<LlmModelDefinition> findCompatiblePreferringProvider(
            ModelTier tier, boolean requireToolCalling, boolean requireStreaming, int minContextWindowTokens, LlmProviderType preferredProvider) {
        List<LlmModelDefinition> compatible = findCompatible(tier, requireToolCalling, requireStreaming, minContextWindowTokens);
        return compatible.stream()
                .sorted((a, b) -> Boolean.compare(b.provider() == preferredProvider, a.provider() == preferredProvider))
                .toList();
    }
}
