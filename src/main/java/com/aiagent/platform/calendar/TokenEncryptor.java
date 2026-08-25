package com.aiagent.platform.calendar;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Minimal application-level AES-256-GCM encryption for OAuth tokens at rest -- this codebase has
 * no pre-existing encryption/secret-management abstraction (confirmed by inspection before this
 * phase), so this is built from the JDK's own {@code javax.crypto} (no new dependency).
 *
 * <p>The key is read from {@code APP_CALENDAR_ENCRYPTION_KEY} (a base64-encoded 32-byte/256-bit
 * value) directly via {@link Value}, mirroring {@code AnthropicLlmProvider}'s {@code
 * ANTHROPIC_API_KEY} pattern: never routed through {@code application.yaml}'s fail-at-startup
 * section, never hardcoded, and validated lazily -- the first time {@link #encrypt}/{@link
 * #decrypt} is actually called, not at boot -- so an environment that never uses Google Calendar
 * integration keeps working without it set.
 *
 * <p>Output format is {@code base64(12-byte random IV || GCM ciphertext+tag)}. A fresh random IV
 * is generated per encryption call (required for GCM -- reusing an IV with the same key breaks
 * its security guarantees); the IV is not secret and is safely stored alongside the ciphertext.
 */
@Component
public class TokenEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int REQUIRED_KEY_LENGTH_BYTES = 32;

    private final String base64Key;
    private final SecureRandom secureRandom = new SecureRandom();

    public TokenEncryptor(@Value("${APP_CALENDAR_ENCRYPTION_KEY:}") String base64Key) {
        this.base64Key = base64Key;
    }

    public String encrypt(String plaintext) {
        SecretKeySpec key = resolveKey();
        byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            // Never include plaintext, key material, or the underlying exception's message (which
            // for some JCE providers can echo input length/details) in a rethrown message.
            throw new CalendarEncryptionNotConfiguredException("Failed to encrypt calendar credential");
        }
    }

    public String decrypt(String encoded) {
        SecretKeySpec key = resolveKey();
        byte[] combined = Base64.getDecoder().decode(encoded);
        if (combined.length <= GCM_IV_LENGTH_BYTES) {
            throw new CalendarEncryptionNotConfiguredException("Stored calendar credential is malformed");
        }
        byte[] iv = new byte[GCM_IV_LENGTH_BYTES];
        byte[] ciphertext = new byte[combined.length - GCM_IV_LENGTH_BYTES];
        System.arraycopy(combined, 0, iv, 0, GCM_IV_LENGTH_BYTES);
        System.arraycopy(combined, GCM_IV_LENGTH_BYTES, ciphertext, 0, ciphertext.length);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new CalendarEncryptionNotConfiguredException("Failed to decrypt calendar credential");
        }
    }

    private SecretKeySpec resolveKey() {
        if (base64Key == null || base64Key.isBlank()) {
            throw new CalendarEncryptionNotConfiguredException(
                    "APP_CALENDAR_ENCRYPTION_KEY is not configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Key);
        } catch (IllegalArgumentException ex) {
            throw new CalendarEncryptionNotConfiguredException(
                    "APP_CALENDAR_ENCRYPTION_KEY is not valid base64");
        }
        if (keyBytes.length != REQUIRED_KEY_LENGTH_BYTES) {
            throw new CalendarEncryptionNotConfiguredException(
                    "APP_CALENDAR_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256)");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
