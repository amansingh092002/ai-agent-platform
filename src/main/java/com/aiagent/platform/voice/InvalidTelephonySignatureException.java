package com.aiagent.platform.voice;

/** Mirrors {@code InvalidWhatsAppWebhookSignatureException} exactly -- an unsigned or wrongly-signed telephony webhook is rejected before it is ever trusted. */
public class InvalidTelephonySignatureException extends RuntimeException {
    public InvalidTelephonySignatureException(String message) {
        super(message);
    }
}
