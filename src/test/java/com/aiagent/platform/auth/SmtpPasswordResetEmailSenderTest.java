package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Plain Mockito unit test -- no Spring context needed (and {@link SmtpPasswordResetEmailSender}
 * is {@code @Profile("prod")}, so it would never be picked up by this project's default
 * "local"-profile test context anyway). Verifies the email actually sent contains a usable reset
 * link built from the configured frontend URL and the real token -- and, by inspection of the
 * class under test having no other logging statement, that the token is never logged.
 */
class SmtpPasswordResetEmailSenderTest {

    @Test
    void sendsEmailContainingResetLinkWithRawToken() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpPasswordResetEmailSender sender =
                new SmtpPasswordResetEmailSender(mailSender, "no-reply@example.com", "https://dashboard.example.com");

        User user = new User();
        user.setEmail("someone@example.com");

        sender.sendPasswordResetEmail(user, "raw-token-value-123");

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());

        SimpleMailMessage sentMessage = captor.getValue();
        assertThat(sentMessage.getFrom()).isEqualTo("no-reply@example.com");
        assertThat(sentMessage.getTo()).containsExactly("someone@example.com");
        assertThat(sentMessage.getText()).contains("https://dashboard.example.com/reset-password?token=raw-token-value-123");
    }
}
