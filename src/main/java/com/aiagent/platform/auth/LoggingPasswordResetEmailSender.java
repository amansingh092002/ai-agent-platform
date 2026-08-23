package com.aiagent.platform.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Dev/local placeholder {@link PasswordResetEmailSender}: logs that a reset was requested,
 * without ever logging the token itself. {@code @Profile("!prod")} makes this structurally
 * impossible to run in production -- {@link SmtpPasswordResetEmailSender} (@Profile("prod")) is
 * the only implementation active there, so a real email is always what actually gets sent in a
 * production deployment, never a log line.
 */
@Service
@Profile("!prod")
public class LoggingPasswordResetEmailSender implements PasswordResetEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingPasswordResetEmailSender.class);

    @Override
    public void sendPasswordResetEmail(User user, String rawResetToken) {
        log.info("Password reset requested for user id {}; email delivery is not yet implemented.", user.getId());
    }
}
