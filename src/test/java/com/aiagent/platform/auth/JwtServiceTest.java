package com.aiagent.platform.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Plain unit tests for {@link JwtService} -- no Spring context needed, since JwtService takes
 * all its configuration via constructor parameters.
 */
class JwtServiceTest {

    private static final String SECRET = "45fbwLN6kCFypDcUCriMslpHHJGiUUkR5eAsd4Y3wC0=";
    private static final String ISSUER = "ai-agent-platform";
    private static final String AUDIENCE = "ai-agent-platform";

    private final JwtService jwtService = new JwtService(SECRET, ISSUER, AUDIENCE, 15);

    @Test
    void validTokenRoundTripsToTheSameUserId() {
        UUID userId = UUID.randomUUID();

        String token = jwtService.generateAccessToken(userId);

        assertThat(jwtService.extractUserId(token)).isEqualTo(userId);
    }

    @Test
    void expiredTokenIsRejected() {
        UUID userId = UUID.randomUUID();
        Instant past = Instant.now().minusSeconds(3600);
        String expiredToken = jwtService.generateAccessToken(userId, past.minusSeconds(60), past);

        assertThatThrownBy(() -> jwtService.extractUserId(expiredToken)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithADifferentSecretIsRejected() {
        JwtService otherJwtService = new JwtService(
                "differentSecretDifferentSecretDifferentSecret1=", ISSUER, AUDIENCE, 15);
        String tokenFromOtherService = otherJwtService.generateAccessToken(UUID.randomUUID());

        assertThatThrownBy(() -> jwtService.extractUserId(tokenFromOtherService)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenWithWrongIssuerIsRejected() {
        JwtService wrongIssuerService = new JwtService(SECRET, "some-other-issuer", AUDIENCE, 15);
        String token = wrongIssuerService.generateAccessToken(UUID.randomUUID());

        assertThatThrownBy(() -> jwtService.extractUserId(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenWithWrongAudienceIsRejected() {
        JwtService wrongAudienceService = new JwtService(SECRET, ISSUER, "some-other-audience", 15);
        String token = wrongAudienceService.generateAccessToken(UUID.randomUUID());

        assertThatThrownBy(() -> jwtService.extractUserId(token)).isInstanceOf(JwtException.class);
    }
}
