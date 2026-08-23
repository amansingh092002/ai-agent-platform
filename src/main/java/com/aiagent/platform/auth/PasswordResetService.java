package com.aiagent.platform.auth;

import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Orchestrates the password-reset flow: token issuance, one-time consumption, and revoking all sessions on success. */
@Service
public class PasswordResetService {

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetEmailSender emailSender;
    private final long expirationMinutes;

    public PasswordResetService(
            UserRepository userRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            RefreshTokenService refreshTokenService,
            PasswordEncoder passwordEncoder,
            PasswordResetEmailSender emailSender,
            @Value("${app.password-reset.expiration-minutes}") long expirationMinutes) {
        this.userRepository = userRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.expirationMinutes = expirationMinutes;
    }

    /** Silently no-ops for an unknown email -- the caller must always return the same generic response either way. */
    @Transactional
    public void initiate(String email) {
        userRepository.findByEmail(email).ifPresent(user -> {
            String rawToken = TokenGenerator.generateUrlSafeToken();

            PasswordResetToken resetToken = new PasswordResetToken();
            resetToken.setUser(user);
            resetToken.setTokenHash(TokenHasher.sha256(rawToken));
            resetToken.setExpiresAt(LocalDateTime.now().plusMinutes(expirationMinutes));
            resetToken.setUsed(false);
            passwordResetTokenRepository.save(resetToken);

            emailSender.sendPasswordResetEmail(user, rawToken);
        });
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        String hash = TokenHasher.sha256(rawToken);
        PasswordResetToken token = passwordResetTokenRepository.findByTokenHash(hash)
                .filter(t -> !t.isUsed())
                .filter(t -> t.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(InvalidResetTokenException::new);

        token.setUsed(true);
        passwordResetTokenRepository.save(token);

        UUID userId = token.getUser().getId();
        User user = userRepository.findById(userId).orElseThrow(InvalidResetTokenException::new);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        refreshTokenService.revokeAllForUser(userId);
    }
}
