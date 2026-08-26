package com.aiagent.platform.instagram;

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
 * Minimal application-level AES-256-GCM encryption for Instagram access tokens at rest -- same
 * mechanism and design as {@code com.aiagent.platform.whatsapp.WhatsAppTokenEncryptor}/{@code
 * com.aiagent.platform.calendar.TokenEncryptor}/{@code com.aiagent.platform.crm.CrmTokenEncryptor}
 * (JDK {@code javax.crypto}, no new dependency, lazy-validated key), reusing that PATTERN rather
 * than the literal class: Instagram tokens use their OWN key ({@code
 * APP_INSTAGRAM_ENCRYPTION_KEY}) so a compromise of one integration's key material does not
 * automatically expose another's -- this codebase's established, already-repeated-three-times
 * convention (see the phase's own "do not create duplicate crypto primitives" requirement, which
 * this satisfies by reusing the approach rather than inventing a new one).
 *
 * <p>Output format is {@code base64(12-byte random IV || GCM ciphertext+tag)}, identical to the
 * other three encryptors.
 */
@Component
public class InstagramTokenEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int REQUIRED_KEY_LENGTH_BYTES = 32;

    private final String base64Key;
    private final SecureRandom secureRandom = new SecureRandom();

    public InstagramTokenEncryptor(@Value("${APP_INSTAGRAM_ENCRYPTION_KEY:}") String base64Key) {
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
            throw new InstagramEncryptionNotConfiguredException("Failed to encrypt Instagram credential");
        }
    }

    public String decrypt(String encoded) {
        SecretKeySpec key = resolveKey();
        byte[] combined = Base64.getDecoder().decode(encoded);
        if (combined.length <= GCM_IV_LENGTH_BYTES) {
            throw new InstagramEncryptionNotConfiguredException("Stored Instagram credential is malformed");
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
            throw new InstagramEncryptionNotConfiguredException("Failed to decrypt Instagram credential");
        }
    }

    private SecretKeySpec resolveKey() {
        if (base64Key == null || base64Key.isBlank()) {
            throw new InstagramEncryptionNotConfiguredException("APP_INSTAGRAM_ENCRYPTION_KEY is not configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Key);
        } catch (IllegalArgumentException ex) {
            throw new InstagramEncryptionNotConfiguredException("APP_INSTAGRAM_ENCRYPTION_KEY is not valid base64");
        }
        if (keyBytes.length != REQUIRED_KEY_LENGTH_BYTES) {
            throw new InstagramEncryptionNotConfiguredException("APP_INSTAGRAM_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256)");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
