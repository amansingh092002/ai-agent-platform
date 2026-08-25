package com.aiagent.platform.crm;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The HubSpot {@link CrmProvider} implementation -- used only when {@code CrmSyncService}
 * determines an organization has an ACTIVE HubSpot connection (see that class). All HubSpot-
 * specific mechanics (OAuth token handling, the raw Contacts/Notes API shape, provider error
 * mapping) live behind {@link HubSpotApiClient}/{@link HubSpotTokenRefreshService} -- this class,
 * like {@code GoogleCalendarBookingProvider}, only ever speaks {@code CrmLeadData}/{@code
 * CrmSyncResult} to its caller, which stays completely provider-agnostic.
 *
 * <p>Never throws on a provider failure -- every method catches {@link CrmReauthRequiredException}
 * and {@link CrmIntegrationException} and returns a safe {@link CrmSyncResult#failure} instead,
 * since a CRM sync problem must never propagate up into (and fail) the tool call that triggered
 * it -- see {@code CrmSyncService}'s Javadoc.
 */
@Component
public class HubSpotCrmProvider implements CrmProvider {

    private static final Logger log = LoggerFactory.getLogger(HubSpotCrmProvider.class);

    private final OrganizationCrmConnectionRepository connectionRepository;
    private final HubSpotTokenRefreshService tokenRefreshService;
    private final HubSpotApiClient apiClient;

    public HubSpotCrmProvider(
            OrganizationCrmConnectionRepository connectionRepository,
            HubSpotTokenRefreshService tokenRefreshService,
            HubSpotApiClient apiClient) {
        this.connectionRepository = connectionRepository;
        this.tokenRefreshService = tokenRefreshService;
        this.apiClient = apiClient;
    }

    @Override
    public CrmProviderType getProviderType() {
        return CrmProviderType.HUBSPOT;
    }

    @Override
    public CrmSyncResult findOrCreateLead(UUID organizationId, CrmLeadData leadData) {
        try {
            String accessToken = validAccessToken(organizationId);
            if (leadData.email() == null || leadData.email().isBlank()) {
                // No email to de-duplicate on -- HubSpot's own search-by-email is the only
                // identifier this integration uses (see the class Javadoc); without one there is
                // nothing safe to match against, so a fresh contact is created every time.
                return CrmSyncResult.success(apiClient.createContact(accessToken, leadData).contactId());
            }
            String existingId = apiClient.findContactIdByEmail(accessToken, leadData.email());
            HubSpotContactResult result = existingId != null
                    ? apiClient.updateContact(accessToken, existingId, leadData)
                    : apiClient.createContact(accessToken, leadData);
            return CrmSyncResult.success(result.contactId());
        } catch (CrmReauthRequiredException ex) {
            return CrmSyncResult.failure(ex.getMessage());
        } catch (CrmIntegrationException ex) {
            log.warn("HubSpot findOrCreateLead failed organizationId={}", organizationId, ex);
            return CrmSyncResult.failure(ex.getMessage());
        }
    }

    @Override
    public CrmSyncResult updateLead(UUID organizationId, String externalId, CrmLeadData leadData) {
        try {
            String accessToken = validAccessToken(organizationId);
            HubSpotContactResult result = apiClient.updateContact(accessToken, externalId, leadData);
            return CrmSyncResult.success(result.contactId());
        } catch (CrmReauthRequiredException ex) {
            return CrmSyncResult.failure(ex.getMessage());
        } catch (CrmIntegrationException ex) {
            log.warn("HubSpot updateLead failed organizationId={} externalId={}", organizationId, externalId, ex);
            return CrmSyncResult.failure(ex.getMessage());
        }
    }

    @Override
    public CrmSyncResult addNote(UUID organizationId, String externalId, String note) {
        try {
            String accessToken = validAccessToken(organizationId);
            apiClient.addNoteToContact(accessToken, externalId, note);
            return CrmSyncResult.success(externalId);
        } catch (CrmReauthRequiredException ex) {
            return CrmSyncResult.failure(ex.getMessage());
        } catch (CrmIntegrationException ex) {
            log.warn("HubSpot addNote failed organizationId={} externalId={}", organizationId, externalId, ex);
            return CrmSyncResult.failure(ex.getMessage());
        }
    }

    private String validAccessToken(UUID organizationId) {
        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT)
                .filter(c -> c.getStatus() == CrmConnectionStatus.CONNECTED)
                .orElseThrow(() -> new IllegalStateException("HubSpotCrmProvider invoked without an active connection -- CrmSyncService should never do this"));
        return tokenRefreshService.getValidAccessToken(connection.getId());
    }
}
