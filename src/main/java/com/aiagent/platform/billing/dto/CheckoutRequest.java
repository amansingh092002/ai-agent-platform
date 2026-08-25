package com.aiagent.platform.billing.dto;

import com.aiagent.platform.billing.BillingPlan;
import jakarta.validation.constraints.NotNull;

/** The frontend may only ever send the plan it wants -- never a Stripe Price ID, amount, or currency (see {@code BillingService#createCheckoutSession}, which maps this to a server-configured price id and never accepts one from the request). */
public record CheckoutRequest(@NotNull BillingPlan plan) {
}
