package com.aiagent.platform.email;

/** {@code errorMessage} is always a safe, user-facing string -- never a raw SMTP exception message or credential detail. */
public record EmailSendResult(boolean success, String errorMessage) {

    public static EmailSendResult ok() {
        return new EmailSendResult(true, null);
    }

    public static EmailSendResult failure(String errorMessage) {
        return new EmailSendResult(false, errorMessage);
    }
}
