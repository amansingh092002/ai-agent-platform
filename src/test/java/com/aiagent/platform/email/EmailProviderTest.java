package com.aiagent.platform.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Plain unit test -- no Spring context. {@link JavaMailSender} is injected via {@link
 * ObjectProvider} (see {@link SmtpEmailProvider}'s Javadoc for why: Spring Boot's mail
 * autoconfiguration only creates that bean when {@code spring.mail.host} is set, which is true in
 * production but never true on the local/test profiles). Covers every documented failure mode:
 * not configured at all, configured but no {@link JavaMailSender} bean present (the local/test
 * default), and a configured sender that itself fails -- none of these ever report a fake success.
 */
class EmailProviderTest {

    private JavaMailSender mailSenderReturning(MimeMessage mimeMessage) {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);
        return mailSender;
    }

    private MimeMessage newMimeMessage() {
        return new MimeMessage(Session.getDefaultInstance(new Properties()));
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<JavaMailSender> providerFor(JavaMailSender mailSenderOrNull) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSenderOrNull);
        return provider;
    }

    @Test
    void notConfiguredWhenNoFromAddressIsSet() {
        SmtpEmailProvider provider = new SmtpEmailProvider(providerFor(null), "", "");

        assertThat(provider.isConfigured()).isFalse();
        EmailSendResult result = provider.sendEmail(new EmailMessage("jane@example.com", "Hi", "Body"));
        assertThat(result.success()).isFalse();
    }

    @Test
    void aConfiguredFromAddressWithNoJavaMailSenderBeanFailsSafelyRatherThanCrashing() {
        // This is the local/test-profile default: spring.mail.host is unset so Spring Boot never
        // creates a JavaMailSender bean at all -- the application must still start (see
        // SmtpEmailProvider's Javadoc) and this method must fail safely, never throw.
        SmtpEmailProvider provider = new SmtpEmailProvider(providerFor(null), "no-reply@example.com", "");

        assertThat(provider.isConfigured()).isTrue();
        EmailSendResult result = provider.sendEmail(new EmailMessage("jane@example.com", "Hi", "Body"));

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isNotBlank();
    }

    @Test
    void aSuccessfulSendReturnsOkAndUsesTheConfiguredSenderIdentity() throws Exception {
        MimeMessage mimeMessage = newMimeMessage();
        JavaMailSender mailSender = mailSenderReturning(mimeMessage);
        SmtpEmailProvider provider = new SmtpEmailProvider(providerFor(mailSender), "no-reply@example.com", "Acme Sales");

        EmailSendResult result = provider.sendEmail(new EmailMessage("jane@example.com", "Hello", "Body text"));

        assertThat(result.success()).isTrue();
        verify(mailSender).send(mimeMessage);
        assertThat(mimeMessage.getSubject()).isEqualTo("Hello");
        assertThat(mimeMessage.getAllRecipients()[0].toString()).contains("jane@example.com");
        assertThat(mimeMessage.getFrom()[0].toString()).contains("no-reply@example.com");
    }

    @Test
    void aMailExceptionDuringSendIsCaughtAndReturnsASafeFailureNeverThrowing() {
        MimeMessage mimeMessage = newMimeMessage();
        JavaMailSender mailSender = mailSenderReturning(mimeMessage);
        doThrow(new MailSendException("SMTP server unreachable: internal detail")).when(mailSender).send(any(MimeMessage.class));
        SmtpEmailProvider provider = new SmtpEmailProvider(providerFor(mailSender), "no-reply@example.com", "");

        EmailSendResult result = provider.sendEmail(new EmailMessage("jane@example.com", "Hello", "Body"));

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).doesNotContain("internal detail").doesNotContain("SMTP server unreachable");
    }

    @Test
    void notConfiguredNeverEvenLooksUpAMailSender() {
        ObjectProvider<JavaMailSender> provider = providerFor(null);
        SmtpEmailProvider emailProvider = new SmtpEmailProvider(provider, "", "");

        emailProvider.sendEmail(new EmailMessage("jane@example.com", "Hi", "Body"));

        verify(provider, never()).getIfAvailable();
    }

    @Test
    void thereIsNoFromFieldOnEmailMessageAtAllSoASenderCanNeverBeSpoofedByTheCaller() {
        // Structural, not runtime: EmailMessage has exactly three components.
        assertThat(EmailMessage.class.getRecordComponents()).extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("recipient", "subject", "body");
    }
}
