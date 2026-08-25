package com.aiagent.platform.crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.crm.dto.ConnectHubSpotResponse;
import com.aiagent.platform.crm.dto.CrmConnectionResponse;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.time.Instant;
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
import tools.jackson.databind.ObjectMapper;

/**
 * Full HTTP-level coverage of the HubSpot CRM integration surface -- real Spring context, real
 * Postgres, real RBAC, {@link HubSpotApiClient} mocked so no automated test ever calls HubSpot.
 * Mirrors {@code CalendarConnectionApiTest} exactly: authorization (OWNER allowed, MEMBER denied,
 * cross-tenant forged organization id denied), the OAuth callback end to end (redirects rather
 * than returning bare JSON), and that no response body ever carries a token.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "APP_CRM_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class CrmConnectionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private HubSpotApiClient apiClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    private record Fixture(String ownerToken, OrganizationResponse org) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("crmowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "CRM Org " + slug);
        return new Fixture(ownerToken, org);
    }

    @Test
    void statusIsNotConnectedByDefaultAndReadableByAnyActiveMember() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "crmmember" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andReturn();
        CrmConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), CrmConnectionResponse.class);

        assertThat(response.status()).isEqualTo(CrmConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void ownerCanInitiateAConnectionAndReceivesAnAuthorizationUrl() throws Exception {
        Fixture fx = setUp("connect");
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        ConnectHubSpotResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), ConnectHubSpotResponse.class);

        assertThat(response.authorizationUrl()).contains("state=");
    }

    @Test
    void aMemberWithoutOrganizationManageCannotInitiateAConnection() throws Exception {
        Fixture fx = setUp("connectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "crmmemberdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aMemberWithoutOrganizationManageCannotDisconnect() throws Exception {
        Fixture fx = setUp("disconnectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "crmdisconnectdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aForgedOrganizationIdTheCallerIsNotAMemberOfIsRejected() throws Exception {
        Fixture ownOrg = setUp("forgedowner");
        Fixture otherOrg = setUp("forgedother");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/integrations/hubspot/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void theOauthCallbackCompletesTheConnectionAndRedirectsToTheDashboardRatherThanReturningJson() throws Exception {
        Fixture fx = setUp("callback");
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        MvcResult connectResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        ConnectHubSpotResponse connectResponse =
                objectMapper.readValue(connectResult.getResponse().getContentAsString(), ConnectHubSpotResponse.class);
        String state = connectResponse.authorizationUrl().substring(connectResponse.authorizationUrl().indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code"))
                .thenReturn(new HubSpotTokenResponse("pat-access", "pat-refresh", Instant.now().plusSeconds(1800)));
        when(apiClient.fetchAccountInfo("pat-access")).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));

        MvcResult callbackResult = mockMvc.perform(get("/api/public/integrations/hubspot/callback")
                        .param("state", state)
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = callbackResult.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).contains("crm=connected");
        assertThat(location).contains(fx.org().id().toString());
        assertThat(callbackResult.getResponse().getContentAsString()).isBlank();
    }

    @Test
    void aCallbackWithAnUnknownStateRedirectsToAGenericErrorPageRatherThanExposingDetail() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/public/integrations/hubspot/callback")
                        .param("state", UUID.randomUUID().toString())
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).contains("crm=error");
    }

    @Test
    void aCallbackReportingAnOauthErrorRedirectsToTheGenericErrorPageWithoutCallingHubSpot() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/public/integrations/hubspot/callback")
                        .param("error", "access_denied"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).contains("crm=error");
        org.mockito.Mockito.verifyNoInteractions(apiClient);
    }

    @Test
    void disconnectingClearsTheConnectionAndAllowsReconnecting() throws Exception {
        Fixture fx = setUp("disconnect");
        connectViaCallback(fx);

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        CrmConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), CrmConnectionResponse.class);
        assertThat(response.status()).isEqualTo(CrmConnectionStatus.DISCONNECTED);
    }

    @Test
    void theStatusResponseNeverContainsAToken() throws Exception {
        Fixture fx = setUp("noleak");
        connectViaCallback(fx);

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("pat-access").doesNotContainIgnoringCase("pat-refresh")
                .doesNotContainIgnoringCase("token");
    }

    @Test
    void theAggregateIntegrationsSummaryReflectsCrmStatusAndIsTenantScoped() throws Exception {
        Fixture fx = setUp("summary");
        connectViaCallback(fx);
        Fixture otherOrg = setUp("summaryother");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"crmStatus\":\"CONNECTED\"");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string(
                        org.hamcrest.Matchers.containsString("\"crmStatus\":\"NOT_CONNECTED\"")));

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken()))
                .andExpect(status().isNotFound());
    }

    private void connectViaCallback(Fixture fx) throws Exception {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://app.hubspot.com/mock?state=" + inv.getArgument(0));
        MvcResult connectResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations/hubspot/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        ConnectHubSpotResponse connectResponse =
                objectMapper.readValue(connectResult.getResponse().getContentAsString(), ConnectHubSpotResponse.class);
        String state = connectResponse.authorizationUrl().substring(connectResponse.authorizationUrl().indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(anyString()))
                .thenReturn(new HubSpotTokenResponse("pat-access", "pat-refresh", Instant.now().plusSeconds(1800)));
        when(apiClient.fetchAccountInfo(anyString())).thenReturn(new HubSpotAccountInfo("example.hubspot.com", "owner@example.com"));
        mockMvc.perform(get("/api/public/integrations/hubspot/callback")
                        .param("state", state)
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection());
    }
}
