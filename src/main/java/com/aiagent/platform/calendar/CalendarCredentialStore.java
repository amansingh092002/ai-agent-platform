package com.aiagent.platform.calendar;

import org.springframework.stereotype.Component;

/**
 * The one place OAuth token plaintext is handled outside a direct Google API call -- callers
 * always go through this class rather than {@link TokenEncryptor} directly, so this Javadoc is
 * the single authoritative statement of the rule: a decrypted token returned from {@link
 * #decryptAccessToken}/{@link #decryptRefreshToken} must be held only in a local variable for the
 * duration of one provider call and must never be assigned to a field, logged, included in a DTO,
 * an API response, an exception message, or an audit record.
 */
@Component
public class CalendarCredentialStore {

    private final TokenEncryptor tokenEncryptor;

    public CalendarCredentialStore(TokenEncryptor tokenEncryptor) {
        this.tokenEncryptor = tokenEncryptor;
    }

    public String encryptAccessToken(String plaintextAccessToken) {
        return tokenEncryptor.encrypt(plaintextAccessToken);
    }

    public String encryptRefreshToken(String plaintextRefreshToken) {
        return tokenEncryptor.encrypt(plaintextRefreshToken);
    }

    public String decryptAccessToken(OrganizationCalendarConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedAccessToken());
    }

    public String decryptRefreshToken(OrganizationCalendarConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedRefreshToken());
    }
}
