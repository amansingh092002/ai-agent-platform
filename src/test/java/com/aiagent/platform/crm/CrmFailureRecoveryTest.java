package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
 * Every documented CRM failure mode (401/403/429/5xx/timeout/revoked-refresh-token), proving the
 * phase's own explicit invariant end to end through the real {@code LeadService.captureLead} ->
 * {@link CrmSyncService} -> {@link HubSpotCrmProvider} chain (real Postgres, {@link
 * HubSpotApiClient} mocked): the local lead is ALWAYS persisted and returned successfully, the
 * failure is recorded honestly on the {@link LeadExternalMapping} row (status {@code FAILED} with
 * a safe {@code lastError}), and it is never misreported as {@code SYNCED}.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CRM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class CrmFailureRecoveryTest {

    @Autowired
    private LeadService leadService;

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
    private UUID connectionId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("CRM Failure Org " + UUID.randomUUID());
        organization.setSlug("crm-failure-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("CRM Failure Agent");
        agent.setSystemPrompt("You are a sales agent.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();

        OrganizationCrmConnection connection = new OrganizationCrmConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CrmProviderType.HUBSPOT);
        connection.setExternalAccountId("example.hubspot.com");
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("pat-access"));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken("pat-refresh"));
        connection.setAccessTokenExpiresAt(Instant.now().plusSeconds(1800));
        connection.setStatus(CrmConnectionStatus.CONNECTED);
        connectionId = connectionRepository.saveAndFlush(connection).getId();
    }

    private LeadCaptureOutcome captureLead(String email) {
        return leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", email, null, null, null, null);
    }

    private void assertLeadPersistedButSyncFailed(LeadCaptureOutcome outcome) {
        assertThat(outcome.lead().getId()).isNotNull();
        assertThat(outcome.lead().getEmail()).isNotNull();
        LeadExternalMapping mapping = mappingRepository.findByLeadIdAndProvider(outcome.lead().getId(), CrmProviderType.HUBSPOT).orElseThrow();
        assertThat(mapping.getStatus()).isEqualTo(CrmSyncStatus.FAILED);
        assertThat(mapping.getExternalId()).isNull();
        assertThat(mapping.getLastError()).isNotBlank();
    }

    @Test
    void anAuthorizationFailureDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.AUTHORIZATION_FAILED, "CRM authorization failed"));

        assertLeadPersistedButSyncFailed(captureLead("auth-failure@example.com"));
    }

    @Test
    void aPermissionDeniedFailureDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.PERMISSION_DENIED, "CRM permission denied"));

        assertLeadPersistedButSyncFailed(captureLead("permission-denied@example.com"));
    }

    @Test
    void aRateLimitedFailureDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.RATE_LIMITED, "CRM is temporarily rate-limiting this request"));

        assertLeadPersistedButSyncFailed(captureLead("rate-limited@example.com"));
    }

    @Test
    void aProviderUnavailableFailureDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.PROVIDER_UNAVAILABLE, "CRM is temporarily unavailable"));

        assertLeadPersistedButSyncFailed(captureLead("provider-unavailable@example.com"));
    }

    @Test
    void aTimeoutDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.TIMEOUT, "CRM request timed out"));

        assertLeadPersistedButSyncFailed(captureLead("timeout@example.com"));
    }

    @Test
    void aMalformedProviderResponseDuringSyncNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.MALFORMED_RESPONSE, "HubSpot returned an unexpected response"));

        assertLeadPersistedButSyncFailed(captureLead("malformed@example.com"));
    }

    @Test
    void anUnexpectedRuntimeFailureDuringSyncNeverPropagatesAndNeverLosesTheLocalLead() {
        when(apiClient.findContactIdByEmail(any(), any())).thenThrow(new RuntimeException("unexpected internal detail"));

        LeadCaptureOutcome outcome = captureLead("unexpected@example.com");

        assertThat(outcome.lead().getId()).isNotNull();
    }

    @Test
    void aRevokedRefreshTokenMarksTheConnectionErrorButStillNeverLosesTheLocalLead() {
        when(apiClient.refreshAccessToken(any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.AUTHORIZATION_FAILED, "CRM authorization failed"));
        // Force the access token to be treated as expired so the sync path attempts a refresh.
        OrganizationCrmConnection connection = connectionRepository.findById(connectionId).orElseThrow();
        connection.setAccessTokenExpiresAt(Instant.now().minusSeconds(60));
        connectionRepository.saveAndFlush(connection);

        LeadCaptureOutcome outcome = captureLead("revoked-refresh@example.com");

        assertLeadPersistedButSyncFailed(outcome);
        OrganizationCrmConnection reloaded = connectionRepository.findById(connectionId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(CrmConnectionStatus.ERROR);
    }

    @Test
    void anEmailIsNeverExposedInASafeErrorMessage() {
        when(apiClient.findContactIdByEmail(any(), any()))
                .thenThrow(new CrmIntegrationException(CrmIntegrationException.Category.PROVIDER_UNAVAILABLE, "CRM is temporarily unavailable"));

        LeadCaptureOutcome outcome = captureLead("no-leak@example.com");

        LeadExternalMapping mapping = mappingRepository.findByLeadIdAndProvider(outcome.lead().getId(), CrmProviderType.HUBSPOT).orElseThrow();
        assertThat(mapping.getLastError()).doesNotContain("no-leak@example.com").doesNotContain("pat-access").doesNotContain("pat-refresh");
    }
}
