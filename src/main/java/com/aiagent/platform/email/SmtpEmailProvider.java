package com.aiagent.platform.email;

import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * The SMTP {@link EmailProvider} implementation -- uses the same {@link JavaMailSender}
 * Spring Boot autoconfigures from {@code spring.mail.*} (see application-prod.yaml) that {@code
 * SmtpPasswordResetEmailSender} already relies on, via the existing {@code
 * spring-boot-starter-mail} dependency (no new library added). Unlike {@code
 * SmtpPasswordResetEmailSender}, this bean is NOT {@code @Profile("prod")}-gated: the {@code
 * send_email} tool must be usable (or fail safely) on every profile, matching {@code
 * AnthropicLlmProvider}'s "works everywhere, fails only at first real use" convention.
 *
 * <p>Spring Boot's mail autoconfiguration only creates a {@link JavaMailSender} bean when {@code
 * spring.mail.host} is set -- true in production, never true on the local/test profiles (see
 * application-local.yaml). {@link JavaMailSender} is therefore injected via {@link ObjectProvider}
 * rather than directly: a hard constructor dependency would fail application context startup
 * itself on any profile without SMTP configured, not just fail the send. When no sender bean
 * exists, or when {@code spring.mail.host} is configured but the server is unreachable/rejects
 * the message, {@link #sendEmail} catches the resulting failure and turns it into a safe {@link
 * EmailSendResult#failure}. There is no fake success path: a misconfigured/unreachable SMTP
 * server always surfaces as a failure result, never a false positive.
 *
 * <p>The sender identity ({@code app.mail.from-address}, optionally {@code app.mail.from-name})
 * always comes from this trusted server configuration -- never from {@link EmailMessage}, which
 * carries no {@code from} field at all (see its Javadoc).
 */
@Component
public class SmtpEmailProvider implements EmailProvider {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailProvider.class);

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String fromAddress;
    private final String fromName;

    public SmtpEmailProvider(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            @Value("${app.mail.from-address:}") String fromAddress,
            @Value("${app.mail.from-name:}") String fromName) {
        this.mailSenderProvider = mailSenderProvider;
        this.fromAddress = fromAddress;
        this.fromName = fromName;
    }

    @Override
    public boolean isConfigured() {
        return fromAddress != null && !fromAddress.isBlank();
    }

    @Override
    public EmailSendResult sendEmail(EmailMessage message) {
        if (!isConfigured()) {
            return EmailSendResult.failure("Email sending is not configured on this server.");
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            log.warn("Email send failed: no SMTP server is configured on this server");
            return EmailSendResult.failure("Email sending is not configured on this server.");
        }
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage);
            if (fromName != null && !fromName.isBlank()) {
                helper.setFrom(fromAddress, fromName);
            } else {
                helper.setFrom(fromAddress);
            }
            helper.setTo(message.recipient());
            helper.setSubject(message.subject());
            helper.setText(message.body());

            mailSender.send(mimeMessage);
            log.info("Email sent");
            return EmailSendResult.ok();
        } catch (MailException | jakarta.mail.MessagingException | UnsupportedEncodingException ex) {
            log.warn("Email send failed", ex);
            return EmailSendResult.failure("Sending the email failed. Please try again later.");
        }
    }
}
