package com.aiagent.platform.whatsapp;

import org.springframework.stereotype.Component;

/** Mirrors {@code CalendarCredentialStore}/{@code CrmCredentialStore} exactly -- the one place WhatsApp access-token plaintext is handled outside a direct Meta API call. A decrypted token returned here must be held only in a local variable for the duration of one provider call -- never a field, never logged, never in a DTO/API response/exception message/audit record. */
@Component
public class WhatsAppCredentialStore {

    private final WhatsAppTokenEncryptor tokenEncryptor;

    public WhatsAppCredentialStore(WhatsAppTokenEncryptor tokenEncryptor) {
        this.tokenEncryptor = tokenEncryptor;
    }

    public String encryptAccessToken(String plaintextAccessToken) {
        return tokenEncryptor.encrypt(plaintextAccessToken);
    }

    public String decryptAccessToken(OrganizationWhatsAppConnection connection) {
        return tokenEncryptor.decrypt(connection.getEncryptedAccessToken());
    }
}
