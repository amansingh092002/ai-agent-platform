package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * {@link MetaInstagramProvider} must never throw -- mirrors {@code WhatsAppProviderTest}'s
 * identical "provider never throws" verification. Uses a real {@link InstagramCredentialStore}
 * bound to a fixed test key so encryption/decryption is genuinely exercised, with only {@link
 * InstagramApiClient} mocked.
 */
class InstagramProviderTest {

    private static final String TEST_KEY = "XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=";

    private OrganizationInstagramConnection connectionWithToken(String plaintextToken) {
        InstagramCredentialStore store = new InstagramCredentialStore(new InstagramTokenEncryptor(TEST_KEY));
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(UUID.randomUUID());
        connection.setInstagramBusinessAccountId("biz-account-1");
        connection.setEncryptedAccessToken(store.encryptAccessToken(plaintextToken));
        connection.setStatus(InstagramConnectionStatus.CONNECTED);
        return connection;
    }

    @Test
    void sendingSucceedsAndDecryptsTheStoredTokenForTheRealCall() {
        InstagramApiClient apiClient = mock(InstagramApiClient.class);
        when(apiClient.sendTextMessage(anyString(), anyString(), anyString(), anyString())).thenReturn("ig-mid-out1");
        MetaInstagramProvider provider = new MetaInstagramProvider(apiClient, new InstagramCredentialStore(new InstagramTokenEncryptor(TEST_KEY)));
        OrganizationInstagramConnection connection = connectionWithToken("plain-access-token");

        InstagramSendResult result = provider.sendTextMessage(connection, "customer-1", "Hello");

        assertThat(result.success()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("ig-mid-out1");
        org.mockito.Mockito.verify(apiClient).sendTextMessage("plain-access-token", "biz-account-1", "customer-1", "Hello");
    }

    @Test
    void aClientFailureBecomesASafeFailureResultRatherThanAnException() {
        InstagramApiClient apiClient = mock(InstagramApiClient.class);
        when(apiClient.sendTextMessage(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new InstagramIntegrationException(InstagramIntegrationException.Category.PROVIDER_UNAVAILABLE, "down"));
        MetaInstagramProvider provider = new MetaInstagramProvider(apiClient, new InstagramCredentialStore(new InstagramTokenEncryptor(TEST_KEY)));
        OrganizationInstagramConnection connection = connectionWithToken("plain-access-token");

        InstagramSendResult result = provider.sendTextMessage(connection, "customer-1", "Hello");

        assertThat(result.success()).isFalse();
        assertThat(result.safeFailureReason()).isNotBlank();
    }

    @Test
    void anUndecryptableTokenBecomesASafeFailureResultRatherThanAnException() {
        InstagramApiClient apiClient = mock(InstagramApiClient.class);
        MetaInstagramProvider provider = new MetaInstagramProvider(apiClient, new InstagramCredentialStore(new InstagramTokenEncryptor(TEST_KEY)));
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(UUID.randomUUID());
        connection.setInstagramBusinessAccountId("biz-account-1");
        connection.setEncryptedAccessToken("not-valid-ciphertext");

        InstagramSendResult result = provider.sendTextMessage(connection, "customer-1", "Hello");

        assertThat(result.success()).isFalse();
        org.mockito.Mockito.verifyNoInteractions(apiClient);
    }
}
