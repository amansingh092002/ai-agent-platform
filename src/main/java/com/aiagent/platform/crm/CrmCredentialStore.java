package com.aiagent.platform.crm;

import org.springframework.stereotype.Component;

/** Mirrors {@code CalendarCredentialStore} exactly -- the one place CRM OAuth token plaintext is handled outside a direct provider call. A decrypted token returned here must be held only in a local variable for the duration of one provider call -- never a field, never logged, never in a DTO/API response/exception message/audit record. */
@Component
public class CrmCredentialStore {

    private final CrmTokenEncryptor tokenEncryptor;

    public CrmCredentialStore(CrmTokenEncryptor tokenEncryptor) {
        this.tokenEncryptor = tokenEncryptor;
    }

    public String encryptAccessToken(String plaintextAccessToken) {
        return tokenEncryptor.encrypt(plaintextAccessToken);
    }

    public String encryptRefreshToken(String plaintextRefreshToken) {
        return tokenEncryptor.encrypt(plaintextRefreshToken);
    }

    public String decryptAccessToken(OrganizationCrmConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedAccessToken());
    }

    public String decryptRefreshToken(OrganizationCrmConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedRefreshToken());
    }
}
