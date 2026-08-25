package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres end to end: {@code LeadService.captureLead} -&gt; {@link CrmSyncService} -&gt;
 * {@link HubSpotCrmProvider}, with {@link HubSpotApiClient} mocked so no automated test ever calls
 * HubSpot. Proves the phase's own explicit invariants: a lead capture always succeeds locally
 * regardless of CRM connection state, a synced lead's external mapping is updated in place on a
 * second capture rather than duplicated, and disconnecting stops synchronization without touching
 * the local lead.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CRM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class LeadCrmSyncTest {

    @Autowired
    private LeadService leadService;

    @Autowired
    private CrmSyncService crmSyncService;

    @Autowired
    private OrganizationCrmConnectionRepository connectionRepository;

    @Autowired
    private LeadExternalMappingRepository mappingRepository;

    @Autowired
    private CrmCredentialStore credentialStore;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private HubSpotApiClient apiClient;

    private UUID organizationId;
    private UUID agentId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Lead CRM Sync Org " + UUID.randomUUID());
        organization.setSlug("lead-crm-sync-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Lead CRM Sync Agent");
        agent.setSystemPrompt("You are a sales agent.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();
    }

    private void connectCrm() {
        OrganizationCrmConnection connection = new OrganizationCrmConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CrmProviderType.HUBSPOT);
        connection.setExternalAccountId("example.hubspot.com");
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("pat-access"));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken("pat-refresh"));
        connection.setAccessTokenExpiresAt(Instant.now().plusSeconds(1800));
        connection.setStatus(CrmConnectionStatus.CONNECTED);
        connectionRepository.saveAndFlush(connection);
    }

    @Test
    void capturingALeadWithNoCrmConnectedSucceedsLocallyAndCreatesNoMapping() {
        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, null, null);

        assertThat(outcome.lead().getId()).isNotNull();
        assertThat(mappingRepository.findByLeadIdAndProvider(outcome.lead().getId(), CrmProviderType.HUBSPOT)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(apiClient);
    }

    @Test
    void capturingALeadWithCrmConnectedCreatesASyncedExternalMapping() {
        connectCrm();
        when(apiClient.findContactIdByEmail("pat-access", "jane@example.com")).thenReturn(null);
        when(apiClient.createContact(any(), any())).thenReturn(new HubSpotContactResult("contact_1"));

        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, null, null);

        LeadExternalMapping mapping = mappingRepository.findByLeadIdAndProvider(outcome.lead().getId(), CrmProviderType.HUBSPOT).orElseThrow();
        assertThat(mapping.getStatus()).isEqualTo(CrmSyncStatus.SYNCED);
        assertThat(mapping.getExternalId()).isEqualTo("contact_1");
        assertThat(mapping.getOrganizationId()).isEqualTo(organizationId);
    }

    @Test
    void recapturingTheSameLeadUpdatesTheExistingMappingRatherThanCreatingASecondOne() {
        connectCrm();
        when(apiClient.findContactIdByEmail("pat-access", "jane@example.com")).thenReturn(null);
        when(apiClient.createContact(any(), any())).thenReturn(new HubSpotContactResult("contact_1"));
        LeadCaptureOutcome first = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, "First inquiry", null);
        when(apiClient.updateContact(org.mockito.ArgumentMatchers.eq("pat-access"), org.mockito.ArgumentMatchers.eq("contact_1"), any()))
                .thenReturn(new HubSpotContactResult("contact_1"));

        LeadCaptureOutcome second = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, "Follow-up", null);

        assertThat(second.lead().getId()).isEqualTo(first.lead().getId());
        assertThat(mappingRepository.findAll().stream()
                .filter(m -> m.getLeadId().equals(first.lead().getId())).count()).isEqualTo(1);
        verify(apiClient).updateContact(org.mockito.ArgumentMatchers.eq("pat-access"), org.mockito.ArgumentMatchers.eq("contact_1"), any());
        // createContact was called exactly once -- by the FIRST capture above; the second capture
        // (this recapture) must go through updateContact only, never a second createContact.
        verify(apiClient, org.mockito.Mockito.times(1)).createContact(any(), any());
    }

    @Test
    void aDisconnectedCrmSkipsSynchronizationWithoutTouchingTheLocalLead() {
        connectCrm();
        OrganizationCrmConnection connection = connectionRepository.findByOrganizationIdAndProvider(organizationId, CrmProviderType.HUBSPOT).orElseThrow();
        connection.setStatus(CrmConnectionStatus.DISCONNECTED);
        connectionRepository.saveAndFlush(connection);

        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, null, null);

        assertThat(outcome.lead().getId()).isNotNull();
        assertThat(mappingRepository.findByLeadIdAndProvider(outcome.lead().getId(), CrmProviderType.HUBSPOT)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(apiClient);
    }

    @Test
    void addingANoteToAnUnsyncedLeadFailsSafelyRatherThanCallingTheProvider() {
        connectCrm();
        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "no-crm-mapping@example.com", null, null, null, null);
        // Simulate a lead whose sync never ran (e.g. captured before CRM was connected) by not stubbing create/find at all -- syncLeadIfConnected already ran during captureLead above and, since findContactIdByEmail/createContact return Mockito defaults (null), the mapping ends up FAILED, not absent.

        CrmSyncResult result = crmSyncService.addNote(organizationId, outcome.lead().getId(), "note text");

        assertThat(result.success()).isFalse();
    }

    @Test
    void addingANoteToASuccessfullySyncedLeadDelegatesToTheProviderWithTheExternalId() {
        connectCrm();
        when(apiClient.findContactIdByEmail("pat-access", "jane@example.com")).thenReturn(null);
        when(apiClient.createContact(any(), any())).thenReturn(new HubSpotContactResult("contact_1"));
        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, null, null);

        CrmSyncResult result = crmSyncService.addNote(organizationId, outcome.lead().getId(), "Interested in a demo");

        assertThat(result.success()).isTrue();
        verify(apiClient).addNoteToContact("pat-access", "contact_1", "Interested in a demo");
    }
}
