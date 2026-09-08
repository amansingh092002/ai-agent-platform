package com.aiagent.platform.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Production {@link ClientInvitationEmailSender}: sends a real email via the same SMTP
 * infrastructure {@code SmtpPasswordResetEmailSender} already uses (no second email provider --
 * see this phase's own "reuse the existing email infrastructure" requirement). Logs only the
 * organization id, never the address or the raw token.
 */
@Service
@Profile("prod")
public class SmtpClientInvitationEmailSender implements ClientInvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpClientInvitationEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String frontendUrl;

    public SmtpClientInvitationEmailSender(
            JavaMailSender mailSender,
            @Value("${app.mail.from-address}") String fromAddress,
            @Value("${app.frontend-url}") String frontendUrl) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void sendClientInvitationEmail(ClientInvitation invitation, String rawInvitationToken) {
        String acceptLink = frontendUrl + "/accept-invitation?token=" + rawInvitationToken;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(invitation.getEmail());
        message.setSubject("You've been invited to " + invitation.getOrganization().getName());
        message.setText(
                "You've been invited to set up your account for " + invitation.getOrganization().getName() + ".\n\n"
                        + "Set your password using the link below. This link expires soon and can only be used once.\n\n"
                        + acceptLink
                        + "\n\nIf you weren't expecting this, you can safely ignore this email.");

        mailSender.send(message);
        log.info("Client invitation email sent for organization id {}", invitation.getOrganization().getId());
    }
}
