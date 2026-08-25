package com.aiagent.platform.email;

/**
 * Provider-neutral abstraction over "how an email actually gets sent" -- {@code SendEmailTool}
 * depends only on this interface, never on a concrete provider directly, so a future provider
 * (e.g. Amazon SES, explicitly not implemented in this phase) can be added without touching the
 * tool. Deliberately one capability ({@link #sendEmail}) -- template emails, attachments, and
 * campaign/sequence features are explicitly out of scope (see the phase's own non-goals).
 */
public interface EmailProvider {

    boolean isConfigured();

    /** Must never report {@link EmailSendResult#success} unless the message was actually handed off for delivery. */
    EmailSendResult sendEmail(EmailMessage message);
}
