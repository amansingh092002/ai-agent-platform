package com.aiagent.platform.auth;

/**
 * Delivers the password-reset link/token to the user. Kept abstract from any real email
 * provider for now -- {@link LoggingPasswordResetEmailSender} is a placeholder implementation
 * until real SMTP/email-provider integration is wired in.
 */
public interface PasswordResetEmailSender {

    void sendPasswordResetEmail(User user, String rawResetToken);
}
