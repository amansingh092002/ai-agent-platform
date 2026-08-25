package com.aiagent.platform.billing;

/** The organization has no Stripe customer yet -- typically the customer portal requested before ever completing a checkout. The organization must check out at least once first. */
public class BillingCustomerNotFoundException extends RuntimeException {

    public BillingCustomerNotFoundException() {
        super("This organization has no billing account yet -- start a checkout first");
    }
}
