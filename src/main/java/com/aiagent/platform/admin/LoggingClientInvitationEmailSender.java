package com.aiagent.platform.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Dev/local/test {@link ClientInvitationEmailSender}: logs that an invitation was created,
 * without ever logging the raw token. {@code @Profile("!prod")} makes this the only active
 * implementation outside production -- see {@code LoggingPasswordResetEmailSender}'s identical
 * reasoning. Automated tests read the invitation's token via {@code ClientInvitationRepository}
 * in the same way {@code PasswordResetService}'s own tests do (re-deriving the hash), never
 * through any HTTP response -- the raw token is never returned by any API in any profile.
 */
@Service
@Profile("!prod")
public class LoggingClientInvitationEmailSender implements ClientInvitationEmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingClientInvitationEmailSender.class);

    @Override
    public void sendClientInvitationEmail(ClientInvitation invitation, String rawInvitationToken) {
        log.info(
                "Client invitation created for organization id {}; email delivery is not yet implemented.",
                invitation.getOrganization().getId());
    }
}
