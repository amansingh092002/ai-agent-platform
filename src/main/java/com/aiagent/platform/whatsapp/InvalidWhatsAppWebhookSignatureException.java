package com.aiagent.platform.whatsapp;

/** Mirrors {@code InvalidStripeWebhookSignatureException} exactly -- an unsigned or wrongly-signed payload is rejected before it is ever parsed for content. */
public class InvalidWhatsAppWebhookSignatureException extends RuntimeException {
    public InvalidWhatsAppWebhookSignatureException(String message) {
        super(message);
    }
}
