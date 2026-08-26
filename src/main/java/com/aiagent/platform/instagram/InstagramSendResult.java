package com.aiagent.platform.instagram;

/** Mirrors {@code WhatsAppSendResult}/{@code CrmSyncResult} exactly -- {@link InstagramProvider} implementations never throw; every outcome, including a failure, is returned as plain data so callers (the webhook handler, {@code ApprovalService}'s resume path) never need to wrap a provider call in a try/catch to stay safe. */
public record InstagramSendResult(boolean success, String providerMessageId, String safeFailureReason) {

    public static InstagramSendResult success(String providerMessageId) {
        return new InstagramSendResult(true, providerMessageId, null);
    }

    public static InstagramSendResult failure(String safeFailureReason) {
        return new InstagramSendResult(false, null, safeFailureReason);
    }
}
