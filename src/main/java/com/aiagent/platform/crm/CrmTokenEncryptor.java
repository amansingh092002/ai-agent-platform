package com.aiagent.platform.crm;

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
 * Minimal application-level AES-256-GCM encryption for CRM OAuth tokens at rest -- same mechanism
 * and design as {@code com.aiagent.platform.calendar.TokenEncryptor} (JDK {@code javax.crypto},
 * no new dependency, lazy-validated key), reusing that PATTERN as the phase's spec asks rather
 * than the literal class: CRM tokens use their OWN key ({@code APP_CRM_ENCRYPTION_KEY}, separate
 * from {@code APP_CALENDAR_ENCRYPTION_KEY}) so the two integrations' credentials are not protected
 * by the same key material -- a compromise of one does not automatically expose the other. This
 * is a deliberate, minor duplication in exchange for that isolation and for not touching Google
 * Calendar's own, already-stable encryption class.
 *
 * <p>Output format is {@code base64(12-byte random IV || GCM ciphertext+tag)}, identical to
 * {@code TokenEncryptor}.
 */
@Component
public class CrmTokenEncryptor {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int REQUIRED_KEY_LENGTH_BYTES = 32;

    private final String base64Key;
    private final SecureRandom secureRandom = new SecureRandom();

    public CrmTokenEncryptor(@Value("${APP_CRM_ENCRYPTION_KEY:}") String base64Key) {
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
            throw new CrmEncryptionNotConfiguredException("Failed to encrypt CRM credential");
        }
    }

    public String decrypt(String encoded) {
        SecretKeySpec key = resolveKey();
        byte[] combined = Base64.getDecoder().decode(encoded);
        if (combined.length <= GCM_IV_LENGTH_BYTES) {
            throw new CrmEncryptionNotConfiguredException("Stored CRM credential is malformed");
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
            throw new CrmEncryptionNotConfiguredException("Failed to decrypt CRM credential");
        }
    }

    private SecretKeySpec resolveKey() {
        if (base64Key == null || base64Key.isBlank()) {
            throw new CrmEncryptionNotConfiguredException("APP_CRM_ENCRYPTION_KEY is not configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(base64Key);
        } catch (IllegalArgumentException ex) {
            throw new CrmEncryptionNotConfiguredException("APP_CRM_ENCRYPTION_KEY is not valid base64");
        }
        if (keyBytes.length != REQUIRED_KEY_LENGTH_BYTES) {
            throw new CrmEncryptionNotConfiguredException("APP_CRM_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256)");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
