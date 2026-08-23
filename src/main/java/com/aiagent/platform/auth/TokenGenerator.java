package com.aiagent.platform.auth;

import java.security.SecureRandom;
import java.util.Base64;

/** Generates cryptographically secure, URL-safe random tokens for refresh/reset tokens. */
final class TokenGenerator {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int TOKEN_BYTE_LENGTH = 32;

    private TokenGenerator() {
    }

    static String generateUrlSafeToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
