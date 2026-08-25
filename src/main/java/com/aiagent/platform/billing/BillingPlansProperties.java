package com.aiagent.platform.billing;

import java.util.EnumMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Binds every plan's {@link PlanLimits} from {@code application.yaml}'s {@code
 * app.billing.plans.*} -- the plan model is entirely backend-owned and centrally configurable
 * (see the phase's own explicit requirement), never hardcoded business numbers scattered through
 * services/controllers. The exact commercial limits are a product decision that lives in
 * configuration, not in this class or in any caller of it.
 */
@Component
@ConfigurationProperties(prefix = "app.billing")
public class BillingPlansProperties {

    private Map<BillingPlan, PlanLimits> plans = new EnumMap<>(BillingPlan.class);

    public Map<BillingPlan, PlanLimits> getPlans() {
        return plans;
    }

    public void setPlans(Map<BillingPlan, PlanLimits> plans) {
        this.plans = plans;
    }

    /** Every plan in {@link BillingPlan} must have a configured entry -- a missing one is a startup-time configuration mistake, never silently treated as "no limit." */
    public PlanLimits require(BillingPlan plan) {
        PlanLimits limits = plans.get(plan);
        if (limits == null) {
            throw new IllegalStateException("No app.billing.plans configuration found for plan " + plan);
        }
        return limits;
    }
}
