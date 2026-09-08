package com.aiagent.platform.auth;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Generates cryptographically secure, URL-safe random tokens for refresh/reset/invitation
 * tokens. Public (not package-private) so {@code com.aiagent.platform.admin}'s client-invitation
 * flow can reuse it -- see {@code ClientInvitation}'s Javadoc for why that flow mirrors
 * {@code PasswordResetToken}'s exact security shape rather than inventing a second one.
 */
public final class TokenGenerator {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int TOKEN_BYTE_LENGTH = 32;

    private TokenGenerator() {
    }

    public static String generateUrlSafeToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
