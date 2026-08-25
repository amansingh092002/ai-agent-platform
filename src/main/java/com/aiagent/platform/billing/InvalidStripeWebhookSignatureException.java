package com.aiagent.platform.billing;

/** The inbound request's {@code Stripe-Signature} header did not verify against {@code STRIPE_WEBHOOK_SECRET} -- an unsigned or forged payload is never processed (see {@code StripeWebhookService}). */
public class InvalidStripeWebhookSignatureException extends RuntimeException {

    public InvalidStripeWebhookSignatureException() {
        super("Invalid webhook signature");
    }
}
