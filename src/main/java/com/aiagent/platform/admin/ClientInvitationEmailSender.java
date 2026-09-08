package com.aiagent.platform.admin;

/**
 * Delivers a client-onboarding invitation link/token to the invited email. Mirrors {@code
 * PasswordResetEmailSender}'s exact structure -- see {@link LoggingClientInvitationEmailSender}
 * (dev/test) and {@link SmtpClientInvitationEmailSender} (prod).
 */
public interface ClientInvitationEmailSender {

    void sendClientInvitationEmail(ClientInvitation invitation, String rawInvitationToken);
}
