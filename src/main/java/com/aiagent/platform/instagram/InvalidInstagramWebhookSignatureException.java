package com.aiagent.platform.instagram;

/** Thrown when an inbound Instagram webhook request's {@code X-Hub-Signature-256} header is missing, malformed, or does not verify against {@code META_INSTAGRAM_APP_SECRET} -- mirrors {@code InvalidWhatsAppWebhookSignatureException} exactly. */
public class InvalidInstagramWebhookSignatureException extends RuntimeException {

    public InvalidInstagramWebhookSignatureException(String message) {
        super(message);
    }
}
