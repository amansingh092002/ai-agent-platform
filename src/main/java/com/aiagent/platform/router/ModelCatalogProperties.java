package com.aiagent.platform.router;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Binds the centralized model catalog from {@code application.yaml}'s {@code app.llm.models.catalog}
 * -- mirrors {@code BillingPlansProperties}' established "the model is entirely backend-owned and
 * centrally configurable, never hardcoded business data scattered through services" pattern.
 */
@Component
@ConfigurationProperties(prefix = "app.llm.models")
public class ModelCatalogProperties {

    private List<LlmModelDefinition> catalog = new ArrayList<>();

    public List<LlmModelDefinition> getCatalog() {
        return catalog;
    }

    public void setCatalog(List<LlmModelDefinition> catalog) {
        this.catalog = catalog;
    }
}
