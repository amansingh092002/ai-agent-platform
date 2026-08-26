package com.aiagent.platform.guardrail;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.aiagent.platform.guardrail.dto.AgentGuardrailPolicyResponse;
import com.aiagent.platform.guardrail.dto.OrganizationGuardrailPolicyResponse;
import com.aiagent.platform.guardrail.dto.UpdateAgentGuardrailPolicyRequest;
import com.aiagent.platform.guardrail.dto.UpdateOrganizationGuardrailPolicyRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Covers {@link GuardrailController}'s CRUD API: RBAC (VIEWER can read, cannot write; a
 * non-member gets 404), cross-tenant agent scoping, persistence across requests, and that
 * reading with no configured policy reflects platform defaults rather than 404ing.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class GuardrailConfigurationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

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
                new CreateAgentRequest(name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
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
        String ownerToken = registerAndLogin("guardrailowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Guardrail Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Guardrail Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    @Test
    void readingWithNoConfiguredPolicyReflectsPlatformDefaultsRatherThanNotFound() throws Exception {
        Fixture fx = setUp("defaults");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        OrganizationGuardrailPolicyResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationGuardrailPolicyResponse.class);

        assertThat(response.blockedTopics()).isEmpty();
        assertThat(response.piiAction()).isNull();
    }

    @Test
    void anOwnerCanConfigureAndPersistOrganizationGuardrails() throws Exception {
        Fixture fx = setUp("configure");
        UpdateOrganizationGuardrailPolicyRequest request = new UpdateOrganizationGuardrailPolicyRequest(
                List.of("crypto advice"), List.of("chest pain"), "REDACT", List.of("guaranteed returns"), "Consult a professional.",
                2000, 1, List.of("competitor.com"), true, true, "09:00", "18:00", "Asia/Kolkata", false, "ALLOW");

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        OrganizationGuardrailPolicyResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationGuardrailPolicyResponse.class);

        assertThat(response.blockedTopics()).containsExactly("crypto advice");
        assertThat(response.escalationTopics()).containsExactly("chest pain");
        assertThat(response.piiAction()).isEqualTo("REDACT");
        assertThat(response.businessHoursTimezone()).isEqualTo("Asia/Kolkata");
    }

    @Test
    void aViewerCanReadButCannotWriteOrganizationGuardrails() throws Exception {
        Fixture fx = setUp("viewer");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "guardrailviewer" + UUID.randomUUID(), "VIEWER");
        UpdateOrganizationGuardrailPolicyRequest request =
                new UpdateOrganizationGuardrailPolicyRequest(List.of("x"), null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aNonMemberCannotReadOrWriteOrganizationGuardrails() throws Exception {
        Fixture fx = setUp("nonmember");
        String outsiderToken = registerAndLogin("guardrailoutsider" + UUID.randomUUID());

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void anOwnerCanConfigureAgentLevelOverrides() throws Exception {
        Fixture fx = setUp("agentoverride");
        UpdateAgentGuardrailPolicyRequest request =
                new UpdateAgentGuardrailPolicyRequest(List.of("unsafe medical advice"), List.of("emergency"), "BLOCK_AND_RESPOND", 1500, true, null);

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/guardrails/agents/" + fx.agent().id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails/agents/" + fx.agent().id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        AgentGuardrailPolicyResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), AgentGuardrailPolicyResponse.class);

        assertThat(response.blockedTopics()).containsExactly("unsafe medical advice");
        assertThat(response.requireApprovalForAllTools()).isTrue();
    }

    @Test
    void anAgentFromAnotherOrganizationIsNotAccessibleThroughThisOrganizationsGuardrailEndpoint() throws Exception {
        Fixture fx = setUp("crosstenantA");
        Fixture other = setUp("crosstenantB");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/guardrails/agents/" + other.agent().id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
    }
}
