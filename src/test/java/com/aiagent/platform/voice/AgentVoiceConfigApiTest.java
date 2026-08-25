package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.voice.dto.AgentVoiceConfigResponse;
import com.aiagent.platform.voice.dto.UpdateAgentVoiceConfigRequest;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Per-agent voice configuration -- defaults, updates, RBAC, and cross-tenant agent isolation. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentVoiceConfigApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void cleanUp() {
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

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("voiceconfig" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Voice Config Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Voice Config Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private UpdateAgentVoiceConfigRequest sampleUpdate() {
        return new UpdateAgentVoiceConfigRequest(
                true, "Polly.Joanna", "en-US", 1.0, "Hi, thanks for calling!", true, 300, "Sorry, please try again later.",
                "09:00", "17:00", "America/New_York", AfterHoursBehavior.VOICEMAIL_MESSAGE, false);
    }

    @Test
    void defaultsAreReturnedForAnAgentWithNoConfigYet() throws Exception {
        Fixture fx = setUp("defaults");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        AgentVoiceConfigResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), AgentVoiceConfigResponse.class);

        assertThat(response.voiceEnabled()).isFalse();
        assertThat(response.transcriptStorageEnabled()).isTrue();
    }

    @Test
    void ownerCanUpdateTheConfigAndItPersists() throws Exception {
        Fixture fx = setUp("update");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleUpdate())))
                .andExpect(status().isOk());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        AgentVoiceConfigResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), AgentVoiceConfigResponse.class);
        assertThat(response.voiceEnabled()).isTrue();
        assertThat(response.voiceId()).isEqualTo("Polly.Joanna");
        assertThat(response.transcriptStorageEnabled()).isFalse();
        assertThat(response.businessHoursStart()).isEqualTo("09:00");
    }

    @Test
    void aMemberWithoutOrganizationManageCannotUpdateTheConfig() throws Exception {
        Fixture fx = setUp("denied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "voiceconfigmember" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleUpdate())))
                .andExpect(status().isForbidden());
    }

    @Test
    void anAgentFromAnotherOrganizationCannotBeConfiguredOrRead() throws Exception {
        Fixture fx = setUp("crosstenant");
        Fixture otherOrg = setUp("crosstenantother");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/organizations/" + otherOrg.org().id() + "/agents/" + fx.agent().id() + "/voice-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOrg.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleUpdate())))
                .andExpect(status().isBadRequest());
    }
}
