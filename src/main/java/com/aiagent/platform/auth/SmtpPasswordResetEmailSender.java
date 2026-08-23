package com.aiagent.platform.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Production {@link PasswordResetEmailSender}: sends a real email via SMTP, using the {@link
 * JavaMailSender} Spring Boot autoconfigures from {@code spring.mail.*} (see
 * application-prod.yaml) once {@code spring-boot-starter-mail} is on the classpath. Active only
 * under the {@code prod} profile -- {@link LoggingPasswordResetEmailSender} covers every other
 * profile. Deliberately configuration-driven SMTP rather than a specific provider SDK (e.g.
 * SendGrid/SES): {@code spring.mail.host} can point at any SMTP-speaking relay (a provider's
 * SMTP endpoint, a corporate relay, etc.) without further code changes.
 *
 * <p>Logs only that an email was sent (and to whom, via user id -- never the address or the
 * token) -- the raw reset token is never written to any log, in this class or anywhere else in
 * the reset flow, in production or otherwise.
 */
@Service
@Profile("prod")
public class SmtpPasswordResetEmailSender implements PasswordResetEmailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpPasswordResetEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String frontendUrl;

    public SmtpPasswordResetEmailSender(
            JavaMailSender mailSender,
            @Value("${app.mail.from-address}") String fromAddress,
            @Value("${app.frontend-url}") String frontendUrl) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void sendPasswordResetEmail(User user, String rawResetToken) {
        String resetLink = frontendUrl + "/reset-password?token=" + rawResetToken;

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(user.getEmail());
        message.setSubject("Reset your password");
        message.setText(
                "We received a request to reset your password.\n\n"
                        + "Reset your password using the link below. This link expires soon and can only be used once.\n\n"
                        + resetLink
                        + "\n\nIf you did not request this, you can safely ignore this email.");

        mailSender.send(message);
        log.info("Password reset email sent for user id {}", user.getId());
    }
}
