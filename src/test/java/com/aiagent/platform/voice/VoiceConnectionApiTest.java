package com.aiagent.platform.voice;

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
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.voice.dto.ConnectVoiceRequest;
import com.aiagent.platform.voice.dto.SetVoiceDefaultAgentRequest;
import com.aiagent.platform.voice.dto.SetVoiceTransferNumberRequest;
import com.aiagent.platform.voice.dto.VoiceConnectionResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Full HTTP-level coverage of the Voice channel management surface -- mirrors {@code WhatsAppConnectionApiTest} exactly. {@link TwilioApiClient} mocked so no automated test ever calls Twilio. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VoiceConnectionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private TwilioApiClient apiClient;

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
        CreateAgentRequest request = new CreateAgentRequest(name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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
        String ownerToken = registerAndLogin("voiceowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Voice Org " + slug);
        return new Fixture(ownerToken, org);
    }

    private void connect(Fixture fx, String phoneNumber) throws Exception {
        when(apiClient.isOwnedPhoneNumber(anyString())).thenReturn(true);
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectVoiceRequest(phoneNumber))))
                .andExpect(status().isNoContent());
    }

    @Test
    void statusIsNotConnectedByDefaultAndReadableByAnyActiveMember() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "voicemember" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andReturn();
        VoiceConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), VoiceConnectionResponse.class);

        assertThat(response.status()).isEqualTo(VoiceConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void ownerCanConnectAVerifiedPhoneNumber() throws Exception {
        Fixture fx = setUp("connect");

        connect(fx, "+15550001111");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        VoiceConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), VoiceConnectionResponse.class);
        assertThat(response.status()).isEqualTo(VoiceConnectionStatus.CONNECTED);
        assertThat(response.phoneNumber()).isEqualTo("+15550001111");
    }

    @Test
    void connectingAPhoneNumberNotOwnedByThePlatformAccountIsRejected() throws Exception {
        Fixture fx = setUp("notowned");
        when(apiClient.isOwnedPhoneNumber(anyString())).thenReturn(false);

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectVoiceRequest("+15559999999"))))
                .andExpect(status().isConflict());
    }

    @Test
    void aMemberWithoutOrganizationManageCannotConnect() throws Exception {
        Fixture fx = setUp("connectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "voicememberdenied" + UUID.randomUUID(), "MEMBER");
        when(apiClient.isOwnedPhoneNumber(anyString())).thenReturn(true);

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectVoiceRequest("+15550002222"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void aForgedOrganizationIdTheCallerIsNotAMemberOfIsRejected() throws Exception {
        Fixture ownOrg = setUp("forgedowner");
        Fixture otherOrg = setUp("forgedother");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void disconnectingClearsTheConnectionAndAllowsReconnecting() throws Exception {
        Fixture fx = setUp("disconnect");
        connect(fx, "+15550003333");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        VoiceConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), VoiceConnectionResponse.class);
        assertThat(response.status()).isEqualTo(VoiceConnectionStatus.DISCONNECTED);
    }

    @Test
    void ownerCanAssignADefaultAgentBelongingToTheSameOrganization() throws Exception {
        Fixture fx = setUp("defaultagent");
        connect(fx, "+15550004444");
        AgentResponse agent = createAgent(fx.ownerToken(), fx.org().id(), "Voice Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/voice/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetVoiceDefaultAgentRequest(agent.id()))))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        VoiceConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), VoiceConnectionResponse.class);
        assertThat(response.defaultAgentId()).isEqualTo(agent.id());
    }

    @Test
    void assigningAnAgentFromAnotherOrganizationAsTheDefaultAgentIsRejected() throws Exception {
        Fixture fx = setUp("crossorgagent");
        connect(fx, "+15550005555");
        Fixture otherOrg = setUp("crossorgagentother");
        AgentResponse foreignAgent = createAgent(otherOrg.ownerToken(), otherOrg.org().id(), "Foreign Agent");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/voice/default-agent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetVoiceDefaultAgentRequest(foreignAgent.id()))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ownerCanSetATransferNumber() throws Exception {
        Fixture fx = setUp("transfer");
        connect(fx, "+15550006666");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/voice/transfer-number")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SetVoiceTransferNumberRequest("+15551110000"))))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        VoiceConnectionResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), VoiceConnectionResponse.class);
        assertThat(response.transferPhoneNumber()).isEqualTo("+15551110000");
    }

    @Test
    void theStatusResponseIsTenantScopedInTheAggregateIntegrationsSummary() throws Exception {
        Fixture fx = setUp("summary");
        connect(fx, "+15550007777");
        Fixture otherOrg = setUp("summaryother");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("\"voiceStatus\":\"CONNECTED\"");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/integrations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("\"voiceStatus\":\"NOT_CONNECTED\"")));
    }
}
