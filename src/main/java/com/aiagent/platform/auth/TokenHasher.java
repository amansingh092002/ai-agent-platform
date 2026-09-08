package com.aiagent.platform.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Hashes high-entropy random tokens (refresh/reset tokens) for storage at rest. Uses a fast
 * cryptographic hash (SHA-256) rather than BCrypt deliberately: BCrypt's slow key-stretching
 * exists to resist brute-forcing low-entropy human passwords, which is irrelevant for an
 * already-256-bit random value, and BCrypt silently truncates input beyond 72 bytes.
 */
public final class TokenHasher {

    private TokenHasher() {
    }

    public static String sha256(String rawValue) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawValue.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}
