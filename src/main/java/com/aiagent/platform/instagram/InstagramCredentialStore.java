package com.aiagent.platform.instagram;

import org.springframework.stereotype.Component;

/** Mirrors {@code WhatsAppCredentialStore}/{@code CalendarCredentialStore} exactly -- the one place Instagram access-token plaintext is handled outside a direct Meta API call. A decrypted token returned here must be held only in a local variable for the duration of one provider call -- never a field, never logged, never in a DTO/API response/exception message/audit record. */
@Component
public class InstagramCredentialStore {

    private final InstagramTokenEncryptor tokenEncryptor;

    public InstagramCredentialStore(InstagramTokenEncryptor tokenEncryptor) {
        this.tokenEncryptor = tokenEncryptor;
    }

    public String encryptAccessToken(String plaintextAccessToken) {
        return tokenEncryptor.encrypt(plaintextAccessToken);
    }

    public String decryptAccessToken(OrganizationInstagramConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedAccessToken());
    }
}
