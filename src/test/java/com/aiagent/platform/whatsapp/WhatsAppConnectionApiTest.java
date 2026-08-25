package com.aiagent.platform.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.whatsapp.dto.ConnectWhatsAppRequest;
import com.aiagent.platform.whatsapp.dto.SetWhatsAppDefaultAgentRequest;
import com.aiagent.platform.whatsapp.dto.WhatsAppConnectionResponse;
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
 * Full HTTP-level coverage of the WhatsApp channel management surface -- real Spring context,
 * real Postgres, real RBAC, {@link WhatsAppApiClient} mocked so no automated test ever calls
 * Meta. Mirrors {@code CrmConnectionApiTest} exactly: authorization (OWNER allowed, MEMBER
 * denied), cross-tenant forged organization id denied, cross-tenant default-agent assignment
 * denied, no response body ever carries a token, and the aggregate integrations summary reflects
 * WhatsApp status.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "APP_WHATSAPP_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class WhatsAppConnectionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private WhatsAppApiClient apiClient;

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
        String ownerToken = registerAndLogin("waowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "WhatsApp Org " + slug);
        return new Fixture(ownerToken, org);
    }

    private void mockSuccessfulExchange(String phoneNumberId) {
        when(apiClient.exchangeCodeForToken(anyString())).thenReturn(new WhatsAppTokenResponse("system-user-token"));
        when(apiClient.fetchPhoneNumberInfo(anyString(), any())).thenReturn(new WhatsAppPhoneNumberInfo("+1 555-0100", "Acme Corp"));
    }

    private void connect(Fixture fx, String phoneNumberId) throws Exception {
        mockSuccessfulExchange(phoneNumberId);
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/whatsapp/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectWhatsAppRequest("signup-code", phoneNumberId, "WABA_1"))))
                .andExpect(status().isNoContent());
    }

    @Test
    void statusIsNotConnectedByDefaultAndReadableByAnyActiveMember() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "wamember" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andReturn();
        WhatsAppConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), WhatsAppConnectionResponse.class);

        assertThat(response.status()).isEqualTo(WhatsAppConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void ownerCanConnectAndTheStatusBecomesConnected() throws Exception {
        Fixture fx = setUp("connect");

        connect(fx, "PHONE_ID_1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        WhatsAppConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), WhatsAppConnectionResponse.class);
        assertThat(response.status()).isEqualTo(WhatsAppConnectionStatus.CONNECTED);
        assertThat(response.displayPhoneNumber()).isEqualTo("+1 555-0100");
    }

    @Test
    void aMemberWithoutOrganizationManageCannotConnect() throws Exception {
        Fixture fx = setUp("connectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "wamemberdenied" + UUID.randomUUID(), "MEMBER");
        mockSuccessfulExchange("PHONE_ID_1");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/whatsapp/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectWhatsAppRequest("signup-code", "PHONE_ID_1", "WABA_1"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void aMemberWithoutOrganizationManageCannotDisconnect() throws Exception {
        Fixture fx = setUp("disconnectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "wadisconnectdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aForgedOrganizationIdTheCallerIsNotAMemberOfIsRejected() throws Exception {
        Fixture ownOrg = setUp("forgedowner");
        Fixture otherOrg = setUp("forgedother");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/organizations/" + otherOrg.org().id() + "/whatsapp/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectWhatsAppRequest("code", "PHONE_ID_X", null))))
                .andExpect(status().isNotFound());
    }

    @Test
    void disconnectingClearsTheConnectionAndAllowsReconnecting() throws Exception {
        Fixture fx = setUp("disconnect");
        connect(fx, "PHONE_ID_1");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        WhatsAppConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), WhatsAppConnectionResponse.class);
        assertThat(response.status()).isEqualTo(WhatsAppConnectionStatus.DISCONNECTED);
    }

    @Test
    void theStatusResponseNeverContainsAToken() throws Exception {
        Fixture fx = setUp("noleak");
        connect(fx, "PHONE_ID_1");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("system-user-token").doesNotContainIgnoringCase("token");
    }

    @Test
    void ownerCanAssignADefaultAgentBelongingToTheSameOrganization() throws Exception {
        Fixture fx = setUp("defaultagent");
        connect(fx, "PHONE_ID_1");
        AgentResponse agent = createAgent(fx.ownerToken(), fx.org().id(), "WA Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/whatsapp/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetWhatsAppDefaultAgentRequest(agent.id()))))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/whatsapp")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        WhatsAppConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), WhatsAppConnectionResponse.class);
        assertThat(response.defaultAgentId()).isEqualTo(agent.id());
    }

    @Test
    void assigningAnAgentFromAnotherOrganizationAsTheDefaultAgentIsRejected() throws Exception {
        Fixture fx = setUp("crossorgagent");
        connect(fx, "PHONE_ID_1");
        Fixture otherOrg = setUp("crossorgagentother");
        AgentResponse foreignAgent = createAgent(otherOrg.ownerToken(), otherOrg.org().id(), "Foreign Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/whatsapp/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetWhatsAppDefaultAgentRequest(foreignAgent.id()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theAggregateIntegrationsSummaryReflectsWhatsappStatusAndIsTenantScoped() throws Exception {
        Fixture fx = setUp("summary");
        connect(fx, "PHONE_ID_1");
        Fixture otherOrg = setUp("summaryother");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"whatsappStatus\":\"CONNECTED\"");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("\"whatsappStatus\":\"NOT_CONNECTED\"")));
    }
}
