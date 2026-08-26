package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
import com.aiagent.platform.instagram.dto.InitiateInstagramConnectionResponse;
import com.aiagent.platform.instagram.dto.InstagramConnectionResponse;
import com.aiagent.platform.instagram.dto.SetInstagramDefaultAgentRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

/**
 * Full HTTP-level coverage of the Instagram channel management surface -- real Spring context,
 * real Postgres, real RBAC, real {@code OAuthState}/callback flow, {@link InstagramApiClient}
 * mocked so no automated test ever calls Meta. Mirrors {@code WhatsAppConnectionApiTest} exactly
 * for authorization/tenant-isolation coverage, plus drives the full classic-redirect OAuth flow
 * (connect -> extract state from the mocked authorization URL -> simulate Meta's callback) since
 * Instagram, unlike WhatsApp's Embedded Signup, returns a URL from {@code /connect} rather than
 * accepting a code directly.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "APP_INSTAGRAM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class InstagramConnectionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private InstagramApiClient apiClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    /** Bypasses Stripe entirely -- mirrors {@code ModelPlanRestrictionTest#giveBilling}, this codebase's established way to pin a plan for a test. */
    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = billingRepository.findByOrganizationId(organizationId).orElseGet(OrganizationBilling::new);
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    @AfterEach
    void cleanUpRateLimitCounters() {
        TestTransaction.end();
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

    private String registerAndLogin(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isCreated());
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "password123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class).accessToken();
    }

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username);
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    private OrganizationResponse createOrganization(String token, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    private AgentResponse createAgent(String token, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request =
                new CreateAgentRequest(name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private record Fixture(String ownerToken, OrganizationResponse org) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("igowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Instagram Org " + slug);
        return new Fixture(ownerToken, org);
    }

    private void mockSuccessfulExchange(String businessAccountId, String username, String displayName) {
        when(apiClient.buildAuthorizationUrl(anyString()))
                .thenAnswer(invocation -> "https://www.instagram.com/oauth/authorize?state=" + invocation.getArgument(0));
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new InstagramTokenResponse("ig-access-token"));
        when(apiClient.fetchIdentity(anyString())).thenReturn(new InstagramIdentityInfo(businessAccountId, username, displayName));
    }

    /** Drives the full classic-redirect flow: POST /connect for the authorization URL, extract the server-generated state, then simulate Meta's callback. */
    private void connect(Fixture fx, String businessAccountId) throws Exception {
        connectAs(fx.ownerToken(), fx.org().id(), businessAccountId);
    }

    private void connectAs(String token, UUID organizationId, String businessAccountId) throws Exception {
        mockSuccessfulExchange(businessAccountId, "acme.ig", "Acme IG");

        MvcResult initiate = mockMvc.perform(post("/api/organizations/" + organizationId + "/instagram/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        InitiateInstagramConnectionResponse response =
                objectMapper.readValue(initiate.getResponse().getContentAsString(), InitiateInstagramConnectionResponse.class);
        String state = UriComponentsBuilder.fromUri(URI.create(response.authorizationUrl()))
                .build()
                .getQueryParams()
                .getFirst("state");

        MvcResult callback = mockMvc.perform(get("/api/public/integrations/instagram/callback").param("state", state).param("code", "auth-code-123"))
                .andExpect(status().isFound())
                .andReturn();
        assertThat(callback.getResponse().getHeader(HttpHeaders.LOCATION)).contains("/settings?instagram=connected");
    }

    @Test
    void statusIsNotConnectedByDefaultAndReadableByAnyActiveMember() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "igmember" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);

        assertThat(response.status()).isEqualTo(InstagramConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void ownerCanConnectThroughTheFullOAuthRedirectFlowAndTheStatusBecomesConnected() throws Exception {
        Fixture fx = setUp("connect");

        connect(fx, "biz-account-connect-1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(response.status()).isEqualTo(InstagramConnectionStatus.CONNECTED);
        assertThat(response.username()).isEqualTo("acme.ig");
    }

    @Test
    void theStatusAliasEndpointReturnsTheSameResponse() throws Exception {
        Fixture fx = setUp("alias");
        connect(fx, "biz-account-alias-1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(response.status()).isEqualTo(InstagramConnectionStatus.CONNECTED);
    }

    @Test
    void aMemberWithoutOrganizationManageCannotConnect() throws Exception {
        Fixture fx = setUp("connectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "igmemberdenied" + UUID.randomUUID(), "MEMBER");
        mockSuccessfulExchange("biz-account-denied", "acme.ig", "Acme IG");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/instagram/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aMemberWithoutOrganizationManageCannotDisconnect() throws Exception {
        Fixture fx = setUp("disconnectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "igdisconnectdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aFreePlanOrganizationCannotConnectBecauseInstagramIsNotEnabledOnItsPlan() throws Exception {
        Fixture fx = setUp("freeplan");
        giveBilling(fx.org().id(), BillingPlan.FREE);
        mockSuccessfulExchange("biz-account-freeplan", "acme.ig", "Acme IG");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/instagram/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isPaymentRequired());
    }

    @Test
    void aBusinessPlanOrganizationCanConnectBecauseInstagramIsEnabledOnItsPlan() throws Exception {
        Fixture fx = setUp("businessplan");
        giveBilling(fx.org().id(), BillingPlan.BUSINESS);

        connect(fx, "biz-account-businessplan-1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(response.status()).isEqualTo(InstagramConnectionStatus.CONNECTED);
    }

    @Test
    void aForgedOrganizationIdTheCallerIsNotAMemberOfIsRejected() throws Exception {
        Fixture ownOrg = setUp("forgedowner");
        Fixture otherOrg = setUp("forgedother");
        mockSuccessfulExchange("biz-account-forged", "acme.ig", "Acme IG");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/organizations/" + otherOrg.org().id() + "/instagram/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void disconnectingClearsTheConnectionAndAllowsReconnecting() throws Exception {
        Fixture fx = setUp("disconnect");
        connect(fx, "biz-account-disconnect-1");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(response.status()).isEqualTo(InstagramConnectionStatus.DISCONNECTED);

        connect(fx, "biz-account-disconnect-1");
        MvcResult reconnected = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        InstagramConnectionResponse reconnectedResponse =
                objectMapper.readValue(reconnected.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(reconnectedResponse.status()).isEqualTo(InstagramConnectionStatus.CONNECTED);
    }

    @Test
    void theStatusResponseNeverContainsAToken() throws Exception {
        Fixture fx = setUp("noleak");
        connect(fx, "biz-account-noleak-1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("ig-access-token").doesNotContainIgnoringCase("token");
    }

    @Test
    void ownerCanAssignADefaultAgentBelongingToTheSameOrganization() throws Exception {
        Fixture fx = setUp("defaultagent");
        connect(fx, "biz-account-defaultagent-1");
        AgentResponse agent = createAgent(fx.ownerToken(), fx.org().id(), "IG Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/instagram/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetInstagramDefaultAgentRequest(agent.id()))))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        InstagramConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(response.defaultAgentId()).isEqualTo(agent.id());
    }

    @Test
    void assigningAnAgentFromAnotherOrganizationAsTheDefaultAgentIsRejected() throws Exception {
        Fixture fx = setUp("crossorgagent");
        connect(fx, "biz-account-crossorgagent-1");
        Fixture otherOrg = setUp("crossorgagentother");
        AgentResponse foreignAgent = createAgent(otherOrg.ownerToken(), otherOrg.org().id(), "Foreign Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/instagram/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetInstagramDefaultAgentRequest(foreignAgent.id()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theSameInstagramBusinessAccountCannotBeConnectedToTwoDifferentOrganizations() throws Exception {
        Fixture firstOrg = setUp("dupacct1");
        Fixture secondOrg = setUp("dupacct2");
        connect(firstOrg, "biz-account-shared-1");

        mockSuccessfulExchange("biz-account-shared-1", "acme.ig", "Acme IG");
        MvcResult initiate = mockMvc.perform(post("/api/organizations/" + secondOrg.org().id() + "/instagram/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondOrg.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        InitiateInstagramConnectionResponse response =
                objectMapper.readValue(initiate.getResponse().getContentAsString(), InitiateInstagramConnectionResponse.class);
        String state = UriComponentsBuilder.fromUri(URI.create(response.authorizationUrl()))
                .build()
                .getQueryParams()
                .getFirst("state");

        MvcResult callback = mockMvc.perform(get("/api/public/integrations/instagram/callback").param("state", state).param("code", "auth-code-456"))
                .andExpect(status().isFound())
                .andReturn();
        assertThat(callback.getResponse().getHeader(HttpHeaders.LOCATION)).contains("/organizations?instagram=error");

        MvcResult secondStatus = mockMvc.perform(get("/api/organizations/" + secondOrg.org().id() + "/instagram")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + secondOrg.ownerToken()))
                .andReturn();
        InstagramConnectionResponse secondResponse =
                objectMapper.readValue(secondStatus.getResponse().getContentAsString(), InstagramConnectionResponse.class);
        assertThat(secondResponse.status()).isEqualTo(InstagramConnectionStatus.NOT_CONNECTED);
    }
}
