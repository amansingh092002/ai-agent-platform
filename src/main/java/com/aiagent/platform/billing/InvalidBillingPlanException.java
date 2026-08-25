package com.aiagent.platform.billing;

/** {@link BillingPlan#FREE} has no Stripe checkout -- it is the default, no-subscription state, so requesting a checkout session for it is a caller error, not a server fault. */
public class InvalidBillingPlanException extends RuntimeException {

    public InvalidBillingPlanException(String message) {
        super(message);
    }
}
