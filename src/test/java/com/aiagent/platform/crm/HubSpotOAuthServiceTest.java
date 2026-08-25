package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.integration.OAuthState;
import com.aiagent.platform.integration.OAuthStateRepository;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (state/connection persistence, the atomic single-use claim, real optimistic
 * locking) with {@link HubSpotApiClient} replaced by a Mockito mock -- no automated test ever
 * calls the real HubSpot API. Covers the phase's explicit OAuth security checklist: valid state,
 * invalid state, expired state, replayed (already-consumed) state, missing code, and a token
 * exchange that never returns a refresh token -- mirrors {@code GoogleOAuthServiceTest} exactly,
 * proving the shared {@link OAuthState}/{@link OAuthStateRepository} mechanism (see their Javadoc)
 * behaves identically for a second provider.
 *
 * <p>{@code APP_CRM_ENCRYPTION_KEY} is a fixed, test-only value so the real {@link
 * CrmTokenEncryptor}/{@link CrmCredentialStore} code paths (not a mock of them) are exercised.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CRM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class HubSpotOAuthServiceTest {

    @Autowired
    private HubSpotOAuthService hubSpotOAuthService;

    @Autowired
    private OAuthStateRepository oauthStateRepository;

    @Autowired
    private OrganizationCrmConnectionRepository connectionRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private HubSpotApiClient apiClient;

    private UUID organizationId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("CRM Test Org " + UUID.randomUUID());
        organization.setSlug("crm-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();
    }

    private HubSpotTokenResponse validTokenResponse() {
        return new HubSpotTokenResponse("pat-access", "pat-refresh", Instant.now().plusSeconds(1800));
    }

    @Test
    void initiatingAConnectionCreatesAnUnpredictableSingleUseState() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));

        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);

        assertThat(url).contains("state=");
        OAuthState state = oauthStateRepository.findAll().stream()
                .filter(s -> s.getOrganizationId().equals(organizationId)).findFirst().orElseThrow();
        assertThat(state.getProvider()).isEqualTo("HUBSPOT");
        assertThat(state.getConsumedAt()).isNull();
    }

    @Test
    void aValidCallbackExchangesTheCodeAndPersistsAConnectedConnection() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code")).thenReturn(validTokenResponse());
        when(apiClient.fetchAccountInfo("pat-access")).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));

        UUID resolvedOrganizationId = hubSpotOAuthService.handleCallback(state, "auth-code");

        assertThat(resolvedOrganizationId).isEqualTo(organizationId);
        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(CrmConnectionStatus.CONNECTED);
        assertThat(connection.getExternalAccountId()).isEqualTo("example.hubspot.com");
        // Never plaintext at rest.
        assertThat(connection.getEncryptedAccessToken()).isNotEqualTo("pat-access");
        assertThat(connection.getEncryptedRefreshToken()).isNotEqualTo("pat-refresh");
    }

    @Test
    void anUnknownStateIsRejected() {
        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(UUID.randomUUID().toString(), "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aMalformedStateIsRejectedWithoutAServerError() {
        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback("not-a-uuid", "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void anExpiredStateIsRejected() {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(42L);
        state.setProvider("HUBSPOT");
        state.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        OAuthState saved = oauthStateRepository.save(state);

        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(saved.getId().toString(), "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aReplayedAlreadyConsumedStateIsRejectedTheSecondTime() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(any())).thenReturn(validTokenResponse());
        when(apiClient.fetchAccountInfo(any())).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));
        hubSpotOAuthService.handleCallback(state, "auth-code");

        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(state, "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aCallbackWithNoAuthorizationCodeIsRejectedWithoutCallingHubSpot() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);

        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(state, null))
                .isInstanceOf(InvalidOAuthStateException.class);
        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(state, "  "))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aTokenExchangeThatNeverReturnsARefreshTokenIsRejectedRatherThanPersistedUnrefreshable() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code"))
                .thenReturn(new HubSpotTokenResponse("pat-access", null, Instant.now().plusSeconds(1800)));

        assertThatThrownBy(() -> hubSpotOAuthService.handleCallback(state, "auth-code"))
                .isInstanceOf(CrmIntegrationException.class);
        assertThat(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT)).isEmpty();
    }

    @Test
    void disconnectingClearsTokensAndMarksDisconnectedButKeepsTheRowForReconnectContext() {
        connectConnection();

        hubSpotOAuthService.disconnect(organizationId);

        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(CrmConnectionStatus.DISCONNECTED);
        assertThat(connection.getEncryptedAccessToken()).isNull();
        assertThat(connection.getEncryptedRefreshToken()).isNull();
        assertThat(connection.getExternalAccountId()).isEqualTo("example.hubspot.com");
    }

    @Test
    void disconnectingAnOrganizationWithNoConnectionThrowsRatherThanSilentlySucceeding() {
        assertThatThrownBy(() -> hubSpotOAuthService.disconnect(organizationId))
                .isInstanceOf(CrmConnectionNotFoundException.class);
    }

    @Test
    void reconnectingAnAlreadyConnectedOrganizationUpdatesTheSameRowRatherThanCreatingASecondOne() {
        connectConnection();

        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(any()))
                .thenReturn(new HubSpotTokenResponse("pat-access-2", "pat-refresh-2", Instant.now().plusSeconds(1800)));
        when(apiClient.fetchAccountInfo(any())).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));

        hubSpotOAuthService.handleCallback(state, "auth-code-2");

        assertThat(connectionRepository.findAll().stream()
                .filter(c -> c.getOrganizationId().equals(organizationId)).count()).isEqualTo(1);
    }

    private void connectConnection() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        String url = hubSpotOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(any())).thenReturn(validTokenResponse());
        when(apiClient.fetchAccountInfo(any())).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));
        hubSpotOAuthService.handleCallback(state, "auth-code");
    }
}
