package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.integration.OAuthState;
import com.aiagent.platform.integration.OAuthStateRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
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
 * Real Postgres (connection + {@code OAuthState} persistence) with {@link InstagramApiClient}
 * replaced by a Mockito mock -- no automated test ever calls the real Meta API. Covers {@link
 * InstagramOAuthService}'s classic-redirect OAuth flow: state creation, successful callback,
 * invalid/expired/replayed state, identity-verification failure, cross-organization account
 * conflict, reconnect updates the same row, disconnect, and default-agent assignment.
 *
 * <p>{@code APP_INSTAGRAM_ENCRYPTION_KEY} is a fixed, test-only value so the real {@link
 * InstagramTokenEncryptor}/{@link InstagramCredentialStore} code paths are exercised.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_INSTAGRAM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class InstagramOAuthTest {

    @Autowired
    private InstagramOAuthService oauthService;

    @Autowired
    private OrganizationInstagramConnectionRepository connectionRepository;

    @Autowired
    private OAuthStateRepository oauthStateRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private InstagramApiClient apiClient;

    private UUID organizationId;
    private Long userId;

    @BeforeEach
    void setUp() {
        organizationId = createOrganization().getId();
        userId = 42L;
    }

    private Organization createOrganization() {
        Organization organization = new Organization();
        organization.setName("Instagram Test Org " + UUID.randomUUID());
        organization.setSlug("ig-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.save(organization);
    }

    private void mockSuccessfulExchange(String businessAccountId) {
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new InstagramTokenResponse("long-lived-token"));
        when(apiClient.fetchIdentity("long-lived-token")).thenReturn(new InstagramIdentityInfo(businessAccountId, "acme_realty", "Acme Realty"));
    }

    @Test
    void initiateConnectionPersistsAServerSideStateAndReturnsAnAuthorizationUrl() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenReturn("https://www.instagram.com/oauth/authorize?state=whatever");

        String url = oauthService.initiateConnection(organizationId, userId);

        assertThat(url).isEqualTo("https://www.instagram.com/oauth/authorize?state=whatever");
        assertThat(oauthStateRepository.findAll()).anySatisfy(state -> {
            assertThat(state.getOrganizationId()).isEqualTo(organizationId);
            assertThat(state.getUserId()).isEqualTo(userId);
            assertThat(state.getProvider()).isEqualTo("INSTAGRAM");
        });
    }

    @Test
    void aValidCallbackPersistsAConnectedConnectionWithAnEncryptedToken() {
        String stateId = persistState();
        mockSuccessfulExchange("17800000000");

        UUID resolvedOrgId = oauthService.handleCallback(stateId, "auth-code");

        assertThat(resolvedOrgId).isEqualTo(organizationId);
        OrganizationInstagramConnection connection = connectionRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(InstagramConnectionStatus.CONNECTED);
        assertThat(connection.getInstagramBusinessAccountId()).isEqualTo("17800000000");
        assertThat(connection.getUsername()).isEqualTo("acme_realty");
        assertThat(connection.getEncryptedAccessToken()).isNotEqualTo("long-lived-token");
    }

    @Test
    void anUnknownStateIsRejected() {
        assertThatThrownBy(() -> oauthService.handleCallback(UUID.randomUUID().toString(), "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
        assertThat(connectionRepository.findByOrganizationId(organizationId)).isEmpty();
    }

    @Test
    void anExpiredStateIsRejected() {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(userId);
        state.setProvider("INSTAGRAM");
        state.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        String stateId = oauthStateRepository.save(state).getId().toString();
        mockSuccessfulExchange("17800000000");

        assertThatThrownBy(() -> oauthService.handleCallback(stateId, "auth-code")).isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aReplayedAlreadyConsumedStateIsRejectedTheSecondTime() {
        String stateId = persistState();
        mockSuccessfulExchange("17800000000");
        oauthService.handleCallback(stateId, "auth-code");

        assertThatThrownBy(() -> oauthService.handleCallback(stateId, "auth-code")).isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void anAccessTokenThatDoesNotActuallyGrantUsableAccessIsRejected() {
        String stateId = persistState();
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new InstagramTokenResponse("long-lived-token"));
        when(apiClient.fetchIdentity("long-lived-token"))
                .thenThrow(new InstagramIntegrationException(InstagramIntegrationException.Category.AUTHORIZATION_FAILED, "not authorized"));

        assertThatThrownBy(() -> oauthService.handleCallback(stateId, "auth-code")).isInstanceOf(InstagramIntegrationException.class);
        assertThat(connectionRepository.findByOrganizationId(organizationId)).isEmpty();
    }

    @Test
    void anInstagramAccountAlreadyConnectedToADifferentOrganizationIsRejected() {
        String firstStateId = persistState();
        mockSuccessfulExchange("17800000000");
        oauthService.handleCallback(firstStateId, "auth-code");

        UUID otherOrganizationId = createOrganization().getId();
        OAuthState otherState = new OAuthState();
        otherState.setOrganizationId(otherOrganizationId);
        otherState.setUserId(userId);
        otherState.setProvider("INSTAGRAM");
        otherState.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        String otherStateId = oauthStateRepository.save(otherState).getId().toString();

        assertThatThrownBy(() -> oauthService.handleCallback(otherStateId, "auth-code-2"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.AUTHORIZATION_FAILED));
        assertThat(connectionRepository.findByOrganizationId(otherOrganizationId)).isEmpty();
    }

    @Test
    void reconnectingTheSameOrganizationUpdatesTheSameRowRatherThanCreatingASecondOne() {
        String firstStateId = persistState();
        mockSuccessfulExchange("17800000000");
        oauthService.handleCallback(firstStateId, "auth-code");

        String secondStateId = persistState();
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new InstagramTokenResponse("long-lived-token-2"));
        when(apiClient.fetchIdentity("long-lived-token-2")).thenReturn(new InstagramIdentityInfo("17800000000", "acme_realty", "Acme Realty"));
        oauthService.handleCallback(secondStateId, "auth-code-2");

        assertThat(connectionRepository.findAll().stream().filter(c -> c.getOrganizationId().equals(organizationId)).count()).isEqualTo(1);
    }

    @Test
    void disconnectingClearsTheTokenAndMarksDisconnectedButKeepsTheRowForReconnectContext() {
        String stateId = persistState();
        mockSuccessfulExchange("17800000000");
        oauthService.handleCallback(stateId, "auth-code");

        oauthService.disconnect(organizationId);

        OrganizationInstagramConnection connection = connectionRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(InstagramConnectionStatus.DISCONNECTED);
        assertThat(connection.getEncryptedAccessToken()).isNull();
        assertThat(connection.getInstagramBusinessAccountId()).isEqualTo("17800000000");
    }

    @Test
    void disconnectingAnOrganizationWithNoConnectionThrowsRatherThanSilentlySucceeding() {
        assertThatThrownBy(() -> oauthService.disconnect(organizationId)).isInstanceOf(InstagramConnectionNotFoundException.class);
    }

    @Test
    void settingADefaultAgentPersistsIt() {
        String stateId = persistState();
        mockSuccessfulExchange("17800000000");
        oauthService.handleCallback(stateId, "auth-code");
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

        oauthService.setDefaultAgent(organizationId, agentId);

        assertThat(connectionRepository.findByOrganizationId(organizationId).orElseThrow().getDefaultAgentId()).isEqualTo(agentId);
    }

    private String persistState() {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(userId);
        state.setProvider("INSTAGRAM");
        state.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        return oauthStateRepository.save(state).getId().toString();
    }
}
