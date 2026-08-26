package com.aiagent.platform.router;

import static org.mockito.Mockito.mock;

import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.llm.LlmPricingService;

/**
 * Shared test helper -- a REAL {@link ModelRouter} wired to an empty {@link ModelCatalog} and a
 * bare {@link PlanLimitService} mock. Sufficient for every test whose agents stay in the default
 * {@link ModelRoutingMode#FIXED} mode, since {@link ModelRoutingPolicy#decide} never touches the
 * catalog's compatibility search or {@code PlanLimitService} at all for {@code FIXED} agents (see
 * its Javadoc) -- it only reports the configured provider/model back unchanged.
 */
public final class ModelRouterTestSupport {

    private ModelRouterTestSupport() {
    }

    public static ModelRouter fixedModeOnlyRouter() {
        return new ModelRouter(fixedModeOnlyPolicy(), mock(PlanLimitService.class));
    }

    /** The streaming counterpart -- see {@link StreamingModelRouter}'s Javadoc; same "FIXED mode never touches the catalog" reasoning applies identically. */
    public static StreamingModelRouter fixedModeOnlyStreamingRouter() {
        return new StreamingModelRouter(fixedModeOnlyPolicy(), mock(PlanLimitService.class));
    }

    private static ModelRoutingPolicy fixedModeOnlyPolicy() {
        ModelCatalog catalog = new ModelCatalog(new ModelCatalogProperties());
        return new ModelRoutingPolicy(catalog, mock(LlmPricingService.class), 300);
    }
}
