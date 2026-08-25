package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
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
 * Cross-tenant security assertions for the CRM integration surface that don't fit neatly under
 * {@code CrmConnectionApiTest} (HTTP/RBAC) or the single-tool unit tests -- specifically, that
 * {@link CrmSyncService}, which is a plain {@code @Service} public API (not gated behind a
 * controller), never lets one organization's trusted {@code organizationId} be combined with
 * another organization's {@code leadId}/mapping to read or mutate that other organization's CRM
 * data. Real Postgres, {@link HubSpotApiClient} mocked.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CRM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class IntegrationSecurityTest {

    @Autowired
    private LeadService leadService;

    @Autowired
    private CrmSyncService crmSyncService;

    @Autowired
    private OrganizationCrmConnectionRepository connectionRepository;

    @Autowired
    private CrmCredentialStore credentialStore;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private HubSpotApiClient apiClient;

    private record Tenant(UUID organizationId, UUID agentId) {
    }

    private Tenant newTenant(String slug) {
        Organization organization = new Organization();
        organization.setName("Security Org " + slug + " " + UUID.randomUUID());
        organization.setSlug("security-org-" + slug + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        UUID organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Security Agent " + slug);
        agent.setSystemPrompt("You are a sales agent.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        UUID agentId = agentRepository.save(agent).getId();

        return new Tenant(organizationId, agentId);
    }

    private void connectCrm(UUID organizationId) {
        OrganizationCrmConnection connection = new OrganizationCrmConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CrmProviderType.HUBSPOT);
        connection.setExternalAccountId("example.hubspot.com");
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("pat-access-" + organizationId));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken("pat-refresh-" + organizationId));
        connection.setAccessTokenExpiresAt(Instant.now().plusSeconds(1800));
        connection.setStatus(CrmConnectionStatus.CONNECTED);
        connectionRepository.saveAndFlush(connection);
    }

    @BeforeEach
    void stubHubSpotSuccess() {
        when(apiClient.findContactIdByEmail(any(), any())).thenReturn(null);
        when(apiClient.createContact(any(), any())).thenReturn(new HubSpotContactResult("contact_shared_namespace"));
    }

    @Test
    void anOrganizationCannotAddACrmNoteToAnotherOrganizationsLeadEvenWithBothCrmsConnected() {
        Tenant tenantA = newTenant("a");
        Tenant tenantB = newTenant("b");
        connectCrm(tenantA.organizationId());
        connectCrm(tenantB.organizationId());

        LeadCaptureOutcome leadInB = leadService.captureLead(
                tenantB.organizationId(), tenantB.agentId(), UUID.randomUUID(), "Jane Doe", "jane@tenant-b.example.com", null, null, null, null);

        // Tenant A's own organizationId (trusted) combined with tenant B's leadId (the value under attack).
        CrmSyncResult result = crmSyncService.addNote(tenantA.organizationId(), leadInB.lead().getId(), "attempted cross-tenant note");

        assertThat(result.success()).isFalse();
        verify(apiClient, never()).addNoteToContact(any(), any(), any());
    }

    @Test
    void anOrganizationCannotAddACrmNoteToAnotherOrganizationsLeadWhenOnlyTheVictimHasCrmConnected() {
        Tenant tenantA = newTenant("noconn");
        Tenant tenantB = newTenant("victim");
        connectCrm(tenantB.organizationId());

        LeadCaptureOutcome leadInB = leadService.captureLead(
                tenantB.organizationId(), tenantB.agentId(), UUID.randomUUID(), "Jane Doe", "jane@victim.example.com", null, null, null, null);

        CrmSyncResult result = crmSyncService.addNote(tenantA.organizationId(), leadInB.lead().getId(), "attempted cross-tenant note");

        // Tenant A has no CRM connection of its own -- rejected before the mapping is even consulted.
        assertThat(result.success()).isFalse();
        assertThat(result.errorMessage()).isEqualTo("No CRM is currently connected for this organization.");
    }

    @Test
    void aRevokedConnectionCanNeverBeUsedToSyncEvenThoughItsRowStillExists() {
        Tenant tenant = newTenant("revoked");
        connectCrm(tenant.organizationId());
        OrganizationCrmConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(tenant.organizationId(), CrmProviderType.HUBSPOT).orElseThrow();
        connection.setStatus(CrmConnectionStatus.DISCONNECTED);
        connectionRepository.saveAndFlush(connection);

        LeadCaptureOutcome outcome = leadService.captureLead(
                tenant.organizationId(), tenant.agentId(), UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, null, null);

        org.mockito.Mockito.verifyNoInteractions(apiClient);
        CrmSyncResult noteResult = crmSyncService.addNote(tenant.organizationId(), outcome.lead().getId(), "note");
        assertThat(noteResult.success()).isFalse();
    }

    @Test
    void leadsCapturedInDifferentOrganizationsWithTheSameEmailSyncToCompletelyIndependentCrmMappings() {
        Tenant tenantA = newTenant("shared1");
        Tenant tenantB = newTenant("shared2");
        connectCrm(tenantA.organizationId());
        connectCrm(tenantB.organizationId());

        LeadCaptureOutcome leadA = leadService.captureLead(
                tenantA.organizationId(), tenantA.agentId(), UUID.randomUUID(), "Jane Doe", "shared@example.com", null, null, null, null);
        LeadCaptureOutcome leadB = leadService.captureLead(
                tenantB.organizationId(), tenantB.agentId(), UUID.randomUUID(), "Jane Doe", "shared@example.com", null, null, null, null);

        assertThat(leadA.lead().getId()).isNotEqualTo(leadB.lead().getId());
        // Tenant A cannot address tenant B's mapping via tenant B's own leadId.
        CrmSyncResult crossResult = crmSyncService.addNote(tenantA.organizationId(), leadB.lead().getId(), "note");
        assertThat(crossResult.success()).isFalse();
    }
}
