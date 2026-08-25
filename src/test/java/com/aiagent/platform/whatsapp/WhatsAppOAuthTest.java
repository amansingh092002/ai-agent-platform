package com.aiagent.platform.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (connection persistence) with {@link WhatsAppApiClient} replaced by a Mockito
 * mock -- no automated test ever calls the real Meta API. Covers {@link
 * WhatsAppOnboardingService}'s Embedded Signup flow: successful connect, phone-number-ownership
 * verification failure, cross-organization phone number conflict, reconnect updates the same row,
 * disconnect, and default-agent assignment. Mirrors {@code HubSpotOAuthServiceTest} in spirit,
 * adapted for the no-{@code OAuthState} Embedded Signup flow (see {@code
 * WhatsAppOnboardingService}'s Javadoc for why no server-side OAuth state is used here).
 *
 * <p>{@code APP_WHATSAPP_ENCRYPTION_KEY} is a fixed, test-only value so the real {@link
 * WhatsAppTokenEncryptor}/{@link WhatsAppCredentialStore} code paths are exercised.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_WHATSAPP_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class WhatsAppOAuthTest {

    @Autowired
    private WhatsAppOnboardingService onboardingService;

    @Autowired
    private OrganizationWhatsAppConnectionRepository connectionRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private WhatsAppApiClient apiClient;

    private UUID organizationId;

    @BeforeEach
    void setUp() {
        organizationId = createOrganization().getId();
    }

    private Organization createOrganization() {
        Organization organization = new Organization();
        organization.setName("WhatsApp Test Org " + UUID.randomUUID());
        organization.setSlug("wa-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.save(organization);
    }

    private void mockSuccessfulExchange(String phoneNumberId) {
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new WhatsAppTokenResponse("system-user-token"));
        when(apiClient.fetchPhoneNumberInfo("system-user-token", phoneNumberId))
                .thenReturn(new WhatsAppPhoneNumberInfo("+1 555-0100", "Acme Corp"));
    }

    @Test
    void aValidConnectPersistsAConnectedConnectionWithAnEncryptedToken() {
        mockSuccessfulExchange("PHONE_ID_1");

        onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1");

        OrganizationWhatsAppConnection connection = connectionRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(WhatsAppConnectionStatus.CONNECTED);
        assertThat(connection.getPhoneNumberId()).isEqualTo("PHONE_ID_1");
        assertThat(connection.getDisplayPhoneNumber()).isEqualTo("+1 555-0100");
        assertThat(connection.getExternalBusinessName()).isEqualTo("Acme Corp");
        assertThat(connection.getEncryptedAccessToken()).isNotEqualTo("system-user-token");
    }

    @Test
    void aPhoneNumberIdTheExchangedTokenDoesNotActuallyGrantAccessToIsRejected() {
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new WhatsAppTokenResponse("system-user-token"));
        when(apiClient.fetchPhoneNumberInfo("system-user-token", "PHONE_ID_1"))
                .thenThrow(new WhatsAppIntegrationException(WhatsAppIntegrationException.Category.AUTHORIZATION_FAILED, "not authorized"));

        assertThatThrownBy(() -> onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1"))
                .isInstanceOf(WhatsAppIntegrationException.class);
        assertThat(connectionRepository.findByOrganizationId(organizationId)).isEmpty();
    }

    @Test
    void aPhoneNumberIdAlreadyConnectedToADifferentOrganizationIsRejected() {
        mockSuccessfulExchange("PHONE_ID_1");
        onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1");
        UUID otherOrganizationId = createOrganization().getId();

        assertThatThrownBy(() -> onboardingService.connect(otherOrganizationId, "signup-code-2", "PHONE_ID_1", "WABA_1"))
                .isInstanceOf(WhatsAppIntegrationException.class)
                .satisfies(ex -> assertThat(((WhatsAppIntegrationException) ex).getCategory())
                        .isEqualTo(WhatsAppIntegrationException.Category.AUTHORIZATION_FAILED));
        assertThat(connectionRepository.findByOrganizationId(otherOrganizationId)).isEmpty();
    }

    @Test
    void reconnectingTheSameOrganizationUpdatesTheSameRowRatherThanCreatingASecondOne() {
        mockSuccessfulExchange("PHONE_ID_1");
        onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1");

        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new WhatsAppTokenResponse("system-user-token-2"));
        when(apiClient.fetchPhoneNumberInfo(anyString(), any())).thenReturn(new WhatsAppPhoneNumberInfo("+1 555-0100", "Acme Corp"));
        onboardingService.connect(organizationId, "signup-code-2", "PHONE_ID_1", "WABA_1");

        assertThat(connectionRepository.findAll().stream().filter(c -> c.getOrganizationId().equals(organizationId)).count()).isEqualTo(1);
    }

    @Test
    void disconnectingClearsTheTokenAndMarksDisconnectedButKeepsTheRowForReconnectContext() {
        mockSuccessfulExchange("PHONE_ID_1");
        onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1");

        onboardingService.disconnect(organizationId);

        OrganizationWhatsAppConnection connection = connectionRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(WhatsAppConnectionStatus.DISCONNECTED);
        assertThat(connection.getEncryptedAccessToken()).isNull();
        assertThat(connection.getPhoneNumberId()).isEqualTo("PHONE_ID_1");
    }

    @Test
    void disconnectingAnOrganizationWithNoConnectionThrowsRatherThanSilentlySucceeding() {
        assertThatThrownBy(() -> onboardingService.disconnect(organizationId)).isInstanceOf(WhatsAppConnectionNotFoundException.class);
    }

    @Test
    void settingADefaultAgentPersistsIt() {
        mockSuccessfulExchange("PHONE_ID_1");
        onboardingService.connect(organizationId, "signup-code", "PHONE_ID_1", "WABA_1");
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Default Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        UUID agentId = agentRepository.save(agent).getId();

        onboardingService.setDefaultAgent(organizationId, agentId);

        assertThat(connectionRepository.findByOrganizationId(organizationId).orElseThrow().getDefaultAgentId()).isEqualTo(agentId);
    }
}
