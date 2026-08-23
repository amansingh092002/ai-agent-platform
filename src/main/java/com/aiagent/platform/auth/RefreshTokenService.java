package com.aiagent.platform.auth;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issues, validates/rotates, and revokes refresh tokens. Raw tokens are never persisted, only their SHA-256 hash. */
@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;
    private final long expirationDays;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            UserRepository userRepository,
            @Value("${app.refresh-token.expiration-days}") long expirationDays) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.expirationDays = expirationDays;
    }

    @Transactional
    public String issue(UUID userId) {
        String rawToken = TokenGenerator.generateUrlSafeToken();

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(userRepository.getReferenceById(userId));
        refreshToken.setTokenHash(TokenHasher.sha256(rawToken));
        refreshToken.setExpiresAt(LocalDateTime.now().plusDays(expirationDays));
        refreshToken.setRevoked(false);
        refreshTokenRepository.save(refreshToken);

        return rawToken;
    }

    /** Validates the raw token (rejecting unknown/expired/revoked), revokes it, and returns the owning user's id. */
    @Transactional
    public UUID validateAndRevoke(String rawToken) {
        String hash = TokenHasher.sha256(rawToken);
        RefreshToken token = refreshTokenRepository.findByTokenHash(hash)
                .filter(t -> !t.isRevoked())
                .filter(t -> t.getExpiresAt().isAfter(LocalDateTime.now()))
                .orElseThrow(InvalidRefreshTokenException::new);

        token.setRevoked(true);
        refreshTokenRepository.save(token);

        return token.getUser().getId();
    }

    /** Revokes one specific token, if it exists. Idempotent/lenient by design: logout never fails on an already-gone token. */
    @Transactional
    public void revoke(String rawToken) {
        String hash = TokenHasher.sha256(rawToken);
        refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        List<RefreshToken> activeTokens = refreshTokenRepository.findByUserIdAndRevokedFalse(userId);
        activeTokens.forEach(token -> token.setRevoked(true));
        refreshTokenRepository.saveAll(activeTokens);
    }
}
