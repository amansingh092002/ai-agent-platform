package com.aiagent.platform.whatsapp;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the WhatsApp Embedded Signup flow end to end -- the business-logic layer {@link
 * WhatsAppConnectionService} (the RBAC-checking facade) delegates to, mirroring {@code
 * HubSpotOAuthService}/{@code GoogleOAuthService}'s identical role split.
 *
 * <p><strong>Deliberately does NOT reuse {@code OAuthState}/{@code OAuthStateRepository}.</strong>
 * Google Calendar and HubSpot both use classic server-redirect OAuth: the browser is redirected
 * to the provider's consent screen and then back to a PUBLIC, unauthenticated callback endpoint
 * on this server, which is why those two need a persisted, single-use, expiring server-side
 * state value to safely recover which organization initiated the flow (never trusting an
 * organizationId in the callback's own query parameters). Meta's WhatsApp Embedded Signup does
 * not work that way: it is a JavaScript SDK popup that returns the {@code code} (plus {@code
 * phoneNumberId}/{@code businessAccountId}) directly to the ALREADY-AUTHENTICATED dashboard page
 * via a {@code message} event -- there is no cross-site redirect back to this server at all, so
 * there is no callback request whose organizationId could ever need to be recovered from
 * anything other than the caller's own authenticated session. {@link #connect} is only ever
 * invoked from {@link WhatsAppConnectionService#connect}, which resolves {@code organizationId}
 * the exact same way every other authenticated, organization-scoped endpoint in this codebase
 * does (the URL path + the caller's verified membership) -- never from Meta or from this
 * request's own body. This satisfies the phase's "never trust organization id from callback
 * query parameters" requirement more strongly than a redirect flow would, since no such
 * parameter is ever read at all.
 *
 * <p><strong>Security (do not weaken):</strong> {@code phoneNumberId} is never trusted merely
 * because the frontend supplied it -- {@link #connect} independently calls {@code
 * WhatsAppApiClient#fetchPhoneNumberInfo} using the JUST-exchanged access token, which fails with
 * an authorization error if that token does not actually grant access to the claimed phone
 * number. Only a successful verification call results in a persisted connection.
 */
@Service
public class WhatsAppOnboardingService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppOnboardingService.class);

    private final OrganizationWhatsAppConnectionRepository connectionRepository;
    private final WhatsAppApiClient apiClient;
    private final WhatsAppCredentialStore credentialStore;

    public WhatsAppOnboardingService(
            OrganizationWhatsAppConnectionRepository connectionRepository,
            WhatsAppApiClient apiClient,
            WhatsAppCredentialStore credentialStore) {
        this.connectionRepository = connectionRepository;
        this.apiClient = apiClient;
        this.credentialStore = credentialStore;
    }

    @Transactional
    public void connect(UUID organizationId, String code, String phoneNumberId, String businessAccountId) {
        WhatsAppTokenResponse token = apiClient.exchangeCodeForToken(code);
        WhatsAppPhoneNumberInfo phoneInfo = apiClient.fetchPhoneNumberInfo(token.accessToken(), phoneNumberId);

        Optional<OrganizationWhatsAppConnection> existingForAnotherOrg = connectionRepository.findByPhoneNumberId(phoneNumberId);
        if (existingForAnotherOrg.isPresent() && !existingForAnotherOrg.get().getOrganizationId().equals(organizationId)) {
            log.warn("WhatsApp phone number already connected to a different organization phoneNumberId={}", phoneNumberId);
            throw new WhatsAppIntegrationException(
                    WhatsAppIntegrationException.Category.AUTHORIZATION_FAILED,
                    "This WhatsApp number is already connected to a different account");
        }

        OrganizationWhatsAppConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseGet(() -> {
                    OrganizationWhatsAppConnection created = new OrganizationWhatsAppConnection();
                    created.setOrganizationId(organizationId);
                    created.setProvider(WhatsAppProviderType.META);
                    return created;
                });
        connection.setPhoneNumberId(phoneNumberId);
        connection.setBusinessAccountId(businessAccountId);
        connection.setDisplayPhoneNumber(phoneInfo.displayPhoneNumber());
        connection.setExternalBusinessName(phoneInfo.verifiedName());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(token.accessToken()));
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
        log.info("WhatsApp connected organizationId={} phoneNumberId={}", organizationId, phoneNumberId);
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationWhatsAppConnection> getConnection(UUID organizationId) {
        return connectionRepository.findByOrganizationId(organizationId);
    }

    @Transactional
    public void disconnect(UUID organizationId) {
        OrganizationWhatsAppConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(WhatsAppConnectionNotFoundException::new);
        connection.setStatus(WhatsAppConnectionStatus.DISCONNECTED);
        connection.setEncryptedAccessToken(null);
        connectionRepository.save(connection);
    }

    @Transactional
    public void setDefaultAgent(UUID organizationId, UUID agentId) {
        OrganizationWhatsAppConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(WhatsAppConnectionNotFoundException::new);
        connection.setDefaultAgentId(agentId);
        connectionRepository.save(connection);
    }
}
