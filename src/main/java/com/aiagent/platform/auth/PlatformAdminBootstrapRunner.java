package com.aiagent.platform.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only mechanism this application has for creating the first {@link PlatformRole#ADMIN}
 * (Phase R1.1) -- there is deliberately no API endpoint, public or otherwise, that can promote a
 * user to ADMIN, since any such endpoint would itself need to be guarded by "is already ADMIN,"
 * which is exactly the bootstrap problem. Reads an operator-controlled email out of the
 * deployment environment ({@code app.platform-admin.bootstrap-email}, unset by default) and, if
 * that email already belongs to a registered user who is not already ADMIN, promotes them.
 *
 * <p>Deliberately does NOT create a new user -- the operator must register a normal account
 * first (through the same public {@code /api/auth/register} every CLIENT uses), then set this
 * environment variable and restart, which is what actually flips them to ADMIN. This keeps
 * "create an account" and "grant platform-administrator access" as two separate, individually
 * auditable actions, and means no password of any kind ever needs to pass through configuration.
 * Idempotent and safe to leave set indefinitely: every subsequent restart is a no-op once the
 * target user is already ADMIN. Unset (the default) or pointing at a nonexistent email is a
 * silent no-op -- this must never be able to crash application startup.
 */
@Component
public class PlatformAdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminBootstrapRunner.class);

    private final UserRepository userRepository;
    private final String bootstrapAdminEmail;

    public PlatformAdminBootstrapRunner(
            UserRepository userRepository,
            @Value("${app.platform-admin.bootstrap-email:}") String bootstrapAdminEmail) {
        this.userRepository = userRepository;
        this.bootstrapAdminEmail = bootstrapAdminEmail;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (bootstrapAdminEmail == null || bootstrapAdminEmail.isBlank()) {
            return;
        }

        userRepository.findByEmail(bootstrapAdminEmail).ifPresentOrElse(
                user -> {
                    if (user.getPlatformRole() != PlatformRole.ADMIN) {
                        user.setPlatformRole(PlatformRole.ADMIN);
                        userRepository.save(user);
                        log.info("Promoted user id {} to platform ADMIN via bootstrap configuration.", user.getId());
                    }
                },
                () -> log.warn(
                        "app.platform-admin.bootstrap-email is set but no registered user has that email yet; "
                                + "register the account first, then restart the application."));
    }
}
