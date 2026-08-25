package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context, no database. Every collaborator is mocked; proves this
 * provider's own decision logic (search-then-create-or-update, and that it NEVER throws on a
 * provider failure -- see the class Javadoc) mirroring {@code GoogleCalendarBookingProviderTest}'s
 * established pattern.
 */
class HubSpotCrmProviderTest {

    private final OrganizationCrmConnectionRepository connectionRepository = mock(OrganizationCrmConnectionRepository.class);
    private final HubSpotTokenRefreshService tokenRefreshService = mock(HubSpotTokenRefreshService.class);
    private final HubSpotApiClient apiClient = mock(HubSpotApiClient.class);
    private final HubSpotCrmProvider provider = new HubSpotCrmProvider(connectionRepository, tokenRefreshService, apiClient);

    private OrganizationCrmConnection connectedConnection(UUID organizationId) {
        OrganizationCrmConnection connection = new OrganizationCrmConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CrmProviderType.HUBSPOT);
        connection.setStatus(CrmConnectionStatus.CONNECTED);
        return connection;
    }

    @Test
    void reportsHubspotAsItsProviderType() {
        assertThat(provider.getProviderType()).isEqualTo(CrmProviderType.HUBSPOT);
    }

    @Test
    void findOrCreateLeadWithNoExistingContactCreatesANewOne() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");
        when(apiClient.findContactIdByEmail("pat-access", "jane@example.com")).thenReturn(null);
        when(apiClient.createContact(eq("pat-access"), any())).thenReturn(new HubSpotContactResult("contact_new"));

        CrmSyncResult result = provider.findOrCreateLead(organizationId, new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.success()).isTrue();
        assertThat(result.externalId()).isEqualTo("contact_new");
        verify(apiClient, never()).updateContact(any(), any(), any());
    }

    @Test
    void findOrCreateLeadWithAnExistingContactUpdatesItInsteadOfCreatingADuplicate() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");
        when(apiClient.findContactIdByEmail("pat-access", "jane@example.com")).thenReturn("contact_existing");
        when(apiClient.updateContact(eq("pat-access"), eq("contact_existing"), any())).thenReturn(new HubSpotContactResult("contact_existing"));

        CrmSyncResult result = provider.findOrCreateLead(organizationId, new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.success()).isTrue();
        assertThat(result.externalId()).isEqualTo("contact_existing");
        verify(apiClient, never()).createContact(any(), any());
    }

    @Test
    void findOrCreateLeadWithNoEmailAlwaysCreatesRatherThanSearching() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");
        when(apiClient.createContact(eq("pat-access"), any())).thenReturn(new HubSpotContactResult("contact_phone_only"));

        CrmSyncResult result = provider.findOrCreateLead(organizationId, new CrmLeadData("John Smith", null, "+15551234567", null, null));

        assertThat(result.success()).isTrue();
        verify(apiClient, never()).findContactIdByEmail(any(), any());
    }

    @Test
    void aProviderFailureDuringFindOrCreateReturnsASafeFailureRatherThanThrowing() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.PROVIDER_UNAVAILABLE, "CRM is temporarily unavailable"));

        CrmSyncResult result = provider.findOrCreateLead(organizationId, new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isEqualTo("CRM is temporarily unavailable");
    }

    @Test
    void aReauthRequiredFailureDuringUpdateReturnsASafeFailureRatherThanThrowing() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenThrow(new CrmReauthRequiredException());

        CrmSyncResult result = provider.updateLead(organizationId, "contact_1", new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).containsIgnoringCase("reconnect");
    }

    @Test
    void addNoteDelegatesToTheApiClientAndReturnsTheSameExternalId() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");

        CrmSyncResult result = provider.addNote(organizationId, "contact_1", "Interested in a demo");

        assertThat(result.success()).isTrue();
        assertThat(result.externalId()).isEqualTo("contact_1");
        verify(apiClient).addNoteToContact("pat-access", "contact_1", "Interested in a demo");
    }

    @Test
    void aProviderFailureDuringAddNoteReturnsASafeFailureRatherThanThrowing() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT))
                .thenReturn(Optional.of(connectedConnection(organizationId)));
        when(tokenRefreshService.getValidAccessToken(any())).thenReturn("pat-access");
        org.mockito.Mockito.doThrow(new CrmIntegrationException(CrmIntegrationException.Category.NOT_FOUND, "The requested CRM record was not found"))
                .when(apiClient).addNoteToContact(any(), any(), any());

        CrmSyncResult result = provider.addNote(organizationId, "contact_missing", "note");

        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isEqualTo("The requested CRM record was not found");
    }

    @Test
    void invokingTheProviderWithoutAnActiveConnectionIsARuntimeInvariantViolationNotASafeFailure() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT)).thenReturn(Optional.empty());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> provider.findOrCreateLead(organizationId, new CrmLeadData("Jane", "jane@example.com", null, null, null)))
                .isInstanceOf(IllegalStateException.class);
    }
}
