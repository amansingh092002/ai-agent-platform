package com.aiagent.platform.router;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.llm.LlmProviderType;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Plain unit test -- no Spring context. Covers the capability-registry query methods ({@link ModelCatalog#findCompatible}/{@link ModelCatalog#findCompatiblePreferringProvider}) directly against a hand-built in-memory catalog. */
class ModelCatalogTest {

    private ModelCatalog catalogWith(LlmModelDefinition... definitions) {
        ModelCatalogProperties properties = new ModelCatalogProperties();
        properties.setCatalog(List.of(definitions));
        return new ModelCatalog(properties);
    }

    private LlmModelDefinition model(LlmProviderType provider, String id, ModelTier tier, boolean toolCalling, boolean streaming, int contextWindow, boolean enabled) {
        return new LlmModelDefinition(provider, id, id, tier, toolCalling, streaming, contextWindow, enabled);
    }

    @Test
    void findCompatibleExcludesDisabledModels() {
        ModelCatalog catalog = catalogWith(model(LlmProviderType.ANTHROPIC, "disabled-fast", ModelTier.FAST, true, true, 100000, false));

        assertThat(catalog.findCompatible(ModelTier.FAST, false, false, 0)).isEmpty();
    }

    @Test
    void findCompatibleExcludesModelsMissingRequiredToolCalling() {
        ModelCatalog catalog = catalogWith(model(LlmProviderType.ANTHROPIC, "no-tools", ModelTier.FAST, false, true, 100000, true));

        assertThat(catalog.findCompatible(ModelTier.FAST, true, false, 0)).isEmpty();
    }

    @Test
    void findCompatibleExcludesModelsMissingRequiredStreaming() {
        ModelCatalog catalog = catalogWith(model(LlmProviderType.ANTHROPIC, "no-streaming", ModelTier.FAST, true, false, 100000, true));

        assertThat(catalog.findCompatible(ModelTier.FAST, false, true, 0)).isEmpty();
    }

    @Test
    void findCompatibleExcludesModelsWithTooSmallAContextWindow() {
        ModelCatalog catalog = catalogWith(model(LlmProviderType.ANTHROPIC, "small-context", ModelTier.FAST, true, true, 1000, true));

        assertThat(catalog.findCompatible(ModelTier.FAST, false, false, 5000)).isEmpty();
        assertThat(catalog.findCompatible(ModelTier.FAST, false, false, 500)).hasSize(1);
    }

    @Test
    void findCompatiblePreferringProviderSortsThePreferredProviderFirst() {
        ModelCatalog catalog = catalogWith(
                model(LlmProviderType.OPENAI, "openai-fast", ModelTier.FAST, true, true, 100000, true),
                model(LlmProviderType.ANTHROPIC, "anthropic-fast", ModelTier.FAST, true, true, 100000, true));

        List<LlmModelDefinition> result = catalog.findCompatiblePreferringProvider(ModelTier.FAST, false, false, 0, LlmProviderType.ANTHROPIC);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).provider()).isEqualTo(LlmProviderType.ANTHROPIC);
    }

    @Test
    void findReturnsTheExactMatchingDefinition() {
        ModelCatalog catalog = catalogWith(model(LlmProviderType.ANTHROPIC, "claude-sonnet-5", ModelTier.BALANCED, true, true, 200000, true));

        assertThat(catalog.find(LlmProviderType.ANTHROPIC, "claude-sonnet-5")).isPresent();
        assertThat(catalog.find(LlmProviderType.ANTHROPIC, "unknown-model")).isEmpty();
    }
}
