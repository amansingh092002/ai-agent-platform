package com.aiagent.platform.instagram;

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
 * Owns the Instagram OAuth flow end to end -- building the authorization URL (state creation),
 * handling the callback (state validation, code exchange, identity verification, connection
 * persistence), and disconnect/default-agent operations. Mirrors {@code GoogleOAuthService}'s
 * role and structure exactly, reusing the SAME provider-neutral {@link OAuthState}/{@link
 * OAuthStateRepository} infrastructure Google Calendar and HubSpot already share (provider label
 * {@code "INSTAGRAM"}) -- never a third, duplicated state mechanism.
 *
 * <p><strong>Why Instagram uses this classic-redirect flow and NOT WhatsApp's Embedded Signup
 * popup</strong> (see {@code WhatsAppOnboardingService}'s Javadoc for that flow's own reasoning):
 * WhatsApp Cloud API's Embedded Signup is a WhatsApp-specific product -- a JS SDK popup that hands
 * a {@code code} directly to the already-authenticated dashboard page via a {@code message}
 * event, with no public callback at all. Instagram Messaging (via "Instagram API with Instagram
 * Login") is a standard OAuth 2.0 authorization-code flow: the browser is redirected to Meta's
 * consent screen and back to a PUBLIC, unauthenticated callback endpoint on this server -- exactly
 * like Google Calendar/HubSpot -- which is why THIS integration needs the persisted, single-use,
 * expiring server-side {@link OAuthState} to safely recover which organization initiated the
 * flow, never trusting an organizationId in the callback's own query parameters.
 *
 * <p><strong>Security (do not weaken):</strong> {@link #handleCallback} resolves the target
 * organization ONLY from the server-side {@link OAuthState} row looked up by the opaque {@code
 * state} value -- it never trusts an organizationId supplied directly by the callback request.
 * {@link OAuthStateRepository#claim} makes the state single-use via one atomic conditional {@code
 * UPDATE}, so a replayed or already-consumed state can never be accepted twice, and an expired
 * one is rejected by the same statement. {@code instagramBusinessAccountId} is never trusted
 * merely because Meta's redirect happened to complete -- {@link #handleCallback} independently
 * calls {@link InstagramApiClient#fetchIdentity} using the JUST-exchanged access token, which
 * fails with an authorization error if that token does not actually grant access to a usable
 * Instagram professional account.
 */
@Service
public class InstagramOAuthService {

    private static final Logger log = LoggerFactory.getLogger(InstagramOAuthService.class);
    private static final String PROVIDER_NAME = "INSTAGRAM";

    private final OAuthStateRepository oauthStateRepository;
    private final OrganizationInstagramConnectionRepository connectionRepository;
    private final InstagramApiClient apiClient;
    private final InstagramCredentialStore credentialStore;
    private final long stateExpirationMinutes;

    public InstagramOAuthService(
            OAuthStateRepository oauthStateRepository,
            OrganizationInstagramConnectionRepository connectionRepository,
            InstagramApiClient apiClient,
            InstagramCredentialStore credentialStore,
            @Value("${app.instagram.oauth-state.expiration-minutes:10}") long stateExpirationMinutes) {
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

    /** Returns the organization the newly (re-)connected Instagram account belongs to -- resolved entirely from server-side state, never from the request. */
    public UUID handleCallback(String stateValue, String code) {
        OAuthState claimedState = claimState(stateValue);
        if (code == null || code.isBlank()) {
            throw new InvalidOAuthStateException();
        }

        InstagramTokenResponse token = apiClient.exchangeCodeForToken(code);
        InstagramIdentityInfo identity = apiClient.fetchIdentity(token.accessToken());

        persistConnection(claimedState.getOrganizationId(), token, identity);
        return claimedState.getOrganizationId();
    }

    /** Not itself annotated {@code @Transactional} -- see {@code GoogleOAuthService#claimState}'s identical Javadoc for why this is still safe (each repository call is individually transactional on its own proxy). */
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

    private void persistConnection(UUID organizationId, InstagramTokenResponse token, InstagramIdentityInfo identity) {
        Optional<OrganizationInstagramConnection> existingForAnotherOrg =
                connectionRepository.findByInstagramBusinessAccountId(identity.instagramBusinessAccountId());
        if (existingForAnotherOrg.isPresent() && !existingForAnotherOrg.get().getOrganizationId().equals(organizationId)) {
            log.warn(
                    "Instagram account already connected to a different organization instagramBusinessAccountId={}",
                    identity.instagramBusinessAccountId());
            throw new InstagramIntegrationException(
                    InstagramIntegrationException.Category.AUTHORIZATION_FAILED,
                    "This Instagram account is already connected to a different organization");
        }

        OrganizationInstagramConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseGet(OrganizationInstagramConnection::new);
        connection.setOrganizationId(organizationId);
        connection.setInstagramBusinessAccountId(identity.instagramBusinessAccountId());
        connection.setUsername(identity.username());
        connection.setDisplayName(identity.displayName());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(token.accessToken()));
        connection.setStatus(InstagramConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
        log.info("Instagram connected organizationId={} instagramBusinessAccountId={}", organizationId, identity.instagramBusinessAccountId());
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationInstagramConnection> getConnection(UUID organizationId) {
        return connectionRepository.findByOrganizationId(organizationId);
    }

    @Transactional
    public void disconnect(UUID organizationId) {
        OrganizationInstagramConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(InstagramConnectionNotFoundException::new);
        connection.setStatus(InstagramConnectionStatus.DISCONNECTED);
        connection.setEncryptedAccessToken(null);
        connectionRepository.save(connection);
    }

    @Transactional
    public void setDefaultAgent(UUID organizationId, UUID agentId) {
        OrganizationInstagramConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(InstagramConnectionNotFoundException::new);
        connection.setDefaultAgentId(agentId);
        connectionRepository.save(connection);
    }
}
