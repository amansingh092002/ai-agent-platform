package com.aiagent.platform.voice;

/** Mirrors {@code WhatsAppSendResult} exactly -- {@link TelephonyProvider} implementations never throw; every outcome, including a failure, is returned as plain data. */
public record TelephonyCallResult(boolean success, String externalCallId, String safeFailureReason) {

    public static TelephonyCallResult success(String externalCallId) {
        return new TelephonyCallResult(true, externalCallId, null);
    }

    public static TelephonyCallResult failure(String safeFailureReason) {
        return new TelephonyCallResult(false, null, safeFailureReason);
    }
}
