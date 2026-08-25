package com.aiagent.platform.whatsapp;

/** Mirrors {@code CrmSyncResult} exactly -- {@link WhatsAppProvider} implementations never throw; every outcome, including a failure, is returned as plain data so callers (the webhook handler, {@code ApprovalService}'s resume path) never need to wrap a provider call in a try/catch to stay safe. */
public record WhatsAppSendResult(boolean success, String providerMessageId, String safeFailureReason) {

    public static WhatsAppSendResult success(String providerMessageId) {
        return new WhatsAppSendResult(true, providerMessageId, null);
    }

    public static WhatsAppSendResult failure(String safeFailureReason) {
        return new WhatsAppSendResult(false, null, safeFailureReason);
    }
}
