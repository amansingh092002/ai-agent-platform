package com.aiagent.platform.billing;

/** Thrown the first time a billing action is actually attempted (never at application startup) with no {@code STRIPE_SECRET_KEY} configured. Mirrors {@code CrmNotConfiguredException}/{@code GoogleCalendarNotConfiguredException} exactly. */
public class BillingNotConfiguredException extends RuntimeException {

    public BillingNotConfiguredException() {
        super("Billing is not configured on this server");
    }
}
