package com.aiagent.platform.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

/**
 * {@link MetaWhatsAppProvider} must never throw -- mirrors {@code HubSpotCrmProviderTest}'s
 * identical "provider never throws" verification. Uses a real {@link WhatsAppCredentialStore}
 * bound to a fixed test key so encryption/decryption is genuinely exercised, with only {@link
 * WhatsAppApiClient} mocked.
 */
class WhatsAppProviderTest {

    private static final String TEST_KEY = "XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=";

    private OrganizationWhatsAppConnection connectionWithToken(String plaintextToken) {
        WhatsAppCredentialStore store = new WhatsAppCredentialStore(new WhatsAppTokenEncryptor(TEST_KEY));
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(java.util.UUID.randomUUID());
        connection.setPhoneNumberId("PHONE_ID_1");
        connection.setEncryptedAccessToken(store.encryptAccessToken(plaintextToken));
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        return connection;
    }

    @Test
    void sendingSucceedsAndDecryptsTheStoredTokenForTheRealCall() {
        WhatsAppApiClient apiClient = mock(WhatsAppApiClient.class);
        when(apiClient.sendTextMessage(anyString(), anyString(), anyString(), anyString())).thenReturn("wamid.OUT1");
        MetaWhatsAppProvider provider = new MetaWhatsAppProvider(apiClient, new WhatsAppCredentialStore(new WhatsAppTokenEncryptor(TEST_KEY)));
        OrganizationWhatsAppConnection connection = connectionWithToken("plain-access-token");

        WhatsAppSendResult result = provider.sendTextMessage(connection, "15551234567", "Hello");

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("wamid.OUT1");
        org.mockito.Mockito.verify(apiClient).sendTextMessage("plain-access-token", "PHONE_ID_1", "15551234567", "Hello");
    }

    @Test
    void aClientFailureBecomesASafeFailureResultRatherThanAnException() {
        WhatsAppApiClient apiClient = mock(WhatsAppApiClient.class);
        when(apiClient.sendTextMessage(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new WhatsAppIntegrationException(WhatsAppIntegrationException.Category.PROVIDER_UNAVAILABLE, "down"));
        MetaWhatsAppProvider provider = new MetaWhatsAppProvider(apiClient, new WhatsAppCredentialStore(new WhatsAppTokenEncryptor(TEST_KEY)));
        OrganizationWhatsAppConnection connection = connectionWithToken("plain-access-token");

        WhatsAppSendResult result = provider.sendTextMessage(connection, "15551234567", "Hello");

        assertThat(result.success()).isFalse();
        assertThat(result.safeFailureReason()).isNotBlank();
    }

    @Test
    void anUndecryptableTokenBecomesASafeFailureResultRatherThanAnException() {
        WhatsAppApiClient apiClient = mock(WhatsAppApiClient.class);
        MetaWhatsAppProvider provider = new MetaWhatsAppProvider(apiClient, new WhatsAppCredentialStore(new WhatsAppTokenEncryptor(TEST_KEY)));
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(java.util.UUID.randomUUID());
        connection.setPhoneNumberId("PHONE_ID_1");
        connection.setEncryptedAccessToken("not-valid-ciphertext");

        WhatsAppSendResult result = provider.sendTextMessage(connection, "15551234567", "Hello");

        assertThat(result.success()).isFalse();
        org.mockito.Mockito.verifyNoInteractions(apiClient);
    }

    @Test
    void markMessageReadNeverThrowsEvenOnFailure() {
        WhatsAppApiClient apiClient = mock(WhatsAppApiClient.class);
        org.mockito.Mockito.doThrow(new WhatsAppIntegrationException(WhatsAppIntegrationException.Category.TIMEOUT, "timeout"))
                .when(apiClient).markMessageRead(anyString(), anyString(), anyString());
        MetaWhatsAppProvider provider = new MetaWhatsAppProvider(apiClient, new WhatsAppCredentialStore(new WhatsAppTokenEncryptor(TEST_KEY)));
        OrganizationWhatsAppConnection connection = connectionWithToken("plain-access-token");

        provider.markMessageRead(connection, "wamid.IN1");
    }
}
