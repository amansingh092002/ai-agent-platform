package com.aiagent.platform.email;

/**
 * A single, already-validated outbound email -- exactly the three fields the phase's spec allows
 * ({@code send_email}'s input is deliberately constrained to recipient/subject/body, see {@code
 * SendEmailTool}). There is no {@code from}/{@code replyTo}/header map here on purpose: the
 * sender identity always comes from trusted server configuration ({@link EmailProvider}
 * implementations own that), never from a caller -- see {@code SendEmailTool}'s Javadoc.
 */
public record EmailMessage(String recipient, String subject, String body) {
}
