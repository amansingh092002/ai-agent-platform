package com.aiagent.platform.crm;

import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.integration.OAuthState;
import com.aiagent.platform.integration.OAuthStateRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the HubSpot OAuth flow end to end -- mirrors {@code GoogleOAuthService} closely, reusing
 * the SAME {@link OAuthState}/{@link OAuthStateRepository} (see their Javadoc: provider-agnostic
 * by design, shared across every OAuth-based integration in this application) rather than
 * duplicating the state-security mechanism, per this phase's own explicit requirement.
 *
 * <p><strong>Security (do not weaken):</strong> {@link #handleCallback} resolves the target
 * organization ONLY from the server-side {@link OAuthState} row looked up by the opaque {@code
 * state} value -- it never trusts an organizationId supplied directly by the callback request.
 * {@link OAuthStateRepository#claim} makes the state single-use via one atomic conditional
 * {@code UPDATE}, so a replayed or already-consumed state can never be accepted twice, and an
 * expired one is rejected by the same statement.
 */
@Service
public class HubSpotOAuthService {

    private static final Logger log = LoggerFactory.getLogger(HubSpotOAuthService.class);
    private static final String PROVIDER_NAME = "HUBSPOT";

    private final OAuthStateRepository oauthStateRepository;
    private final OrganizationCrmConnectionRepository connectionRepository;
    private final HubSpotApiClient apiClient;
    private final CrmCredentialStore credentialStore;
    private final long stateExpirationMinutes;

    public HubSpotOAuthService(
            OAuthStateRepository oauthStateRepository,
            OrganizationCrmConnectionRepository connectionRepository,
            HubSpotApiClient apiClient,
            CrmCredentialStore credentialStore,
            @Value("${app.crm.oauth-state.expiration-minutes:10}") long stateExpirationMinutes) {
        this.oauthStateRepository = oauthStateRepository;
        this.connectionRepository = connectionRepository;
        this.apiClient = apiClient;
        this.credentialStore = credentialStore;
        this.stateExpirationMinutes = stateExpirationMinutes;
    }

    @Transactional
    public String initiateConnection(UUID organizationId, Long userId) {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(userId);
        state.setProvider(PROVIDER_NAME);
        state.setExpiresAt(LocalDateTime.now().plusMinutes(stateExpirationMinutes));
        OAuthState saved = oauthStateRepository.save(state);
        return apiClient.buildAuthorizationUrl(saved.getId().toString());
    }

    /** Returns the organization the newly (re-)connected CRM belongs to -- resolved entirely from server-side state, never from the request. */
    public UUID handleCallback(String stateValue, String code) {
        OAuthState claimedState = claimState(stateValue);
        if (code == null || code.isBlank()) {
            throw new InvalidOAuthStateException();
        }

        HubSpotTokenResponse token = apiClient.exchangeCodeForToken(code);
        if (token.refreshToken() == null || token.refreshToken().isBlank()) {
            log.warn("HubSpot OAuth callback returned no refresh token organizationId={}", claimedState.getOrganizationId());
            throw new CrmIntegrationException(
                    CrmIntegrationException.Category.AUTHORIZATION_FAILED,
                    "HubSpot did not grant offline access. Please try connecting again.");
        }
        HubSpotAccountInfo accountInfo = apiClient.fetchAccountInfo(token.accessToken());

        persistConnection(claimedState.getOrganizationId(), token, accountInfo);
        return claimedState.getOrganizationId();
    }

    /** Not itself {@code @Transactional} -- see {@code GoogleOAuthService#claimState}'s identical Javadoc for why this is still safe. */
    private OAuthState claimState(String stateValue) {
        UUID stateId;
        try {
            stateId = UUID.fromString(stateValue);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new InvalidOAuthStateException();
        }
        int claimed = oauthStateRepository.claim(stateId, LocalDateTime.now());
        if (claimed == 0) {
            throw new InvalidOAuthStateException();
        }
        return oauthStateRepository.findById(stateId).orElseThrow(InvalidOAuthStateException::new);
    }

    private void persistConnection(UUID organizationId, HubSpotTokenResponse token, HubSpotAccountInfo accountInfo) {
        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT)
                .orElseGet(() -> {
                    OrganizationCrmConnection created = new OrganizationCrmConnection();
                    created.setOrganizationId(organizationId);
                    created.setProvider(CrmProviderType.HUBSPOT);
                    return created;
                });
        connection.setExternalAccountId(accountInfo.hubDomain() != null ? accountInfo.hubDomain() : accountInfo.user());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(token.accessToken()));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken(token.refreshToken()));
        connection.setAccessTokenExpiresAt(token.expiresAt());
        connection.setStatus(CrmConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationCrmConnection> getConnection(UUID organizationId) {
        return connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT);
    }

    @Transactional
    public void disconnect(UUID organizationId) {
        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT)
                .orElseThrow(CrmConnectionNotFoundException::new);
        connection.setStatus(CrmConnectionStatus.DISCONNECTED);
        connection.setEncryptedAccessToken(null);
        connection.setEncryptedRefreshToken(null);
        connection.setAccessTokenExpiresAt(null);
        connectionRepository.save(connection);
    }
}
