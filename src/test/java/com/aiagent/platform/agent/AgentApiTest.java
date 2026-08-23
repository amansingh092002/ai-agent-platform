package com.aiagent.platform.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentStatusRequest;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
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
import tools.jackson.databind.type.TypeFactory;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    private String registerAndLogin(String username, String password) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(username, username + "@example.com", password))))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn();

        AuthTokenResponse tokens =
                objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class);
        return tokens.accessToken();
    }

    private OrganizationResponse createOrganization(String accessToken, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    /** Registers {@code username}, then has {@code ownerToken} add them to {@code organizationId} with the given system role. */
    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName)
            throws Exception {
        String memberToken = registerAndLogin(username, "password123");
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();

        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    private CreateAgentRequest validCreateRequest(String name) {
        return new CreateAgentRequest(
                name,
                "A helpful assistant",
                "You are a helpful assistant.",
                LlmProviderType.ANTHROPIC,
                "claude-sonnet-5",
                0.7,
                1024);
    }

    private UpdateAgentRequest validUpdateRequest(String name) {
        return new UpdateAgentRequest(
                name, "A helpful assistant", "You are a helpful assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private List<AgentResponse> listAgents(String accessToken, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, AgentResponse.class));
    }

    // ---- create / validate ----

    @Test
    void ownerCanCreateAgent() throws Exception {
        String ownerToken = registerAndLogin("owner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Agent Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Support Bot"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.organizationId").value(org.id().toString()))
                .andExpect(jsonPath("$.name").value("Support Bot"))
                .andExpect(jsonPath("$.model").value("claude-sonnet-5"))
                .andExpect(jsonPath("$.temperature").value(0.7))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void createAgentRejectsBlankName() throws Exception {
        String ownerToken = registerAndLogin("validator" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Validation Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateAgentRequest("", "d", "prompt", LlmProviderType.ANTHROPIC, "model", 0.5, 1024))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createAgentRejectsTemperatureOutOfRange() throws Exception {
        String ownerToken = registerAndLogin("tempvalidator" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Temp Validation Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateAgentRequest("Bot", "d", "prompt", LlmProviderType.ANTHROPIC, "model", 2.5, 1024))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createAgentRejectsBlankSystemPrompt() throws Exception {
        String ownerToken = registerAndLogin("promptvalidator" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Prompt Validation Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateAgentRequest("Bot", "d", "", LlmProviderType.ANTHROPIC, "model", 0.5, 1024))))
                .andExpect(status().isBadRequest());
    }

    // ---- list / get / update / archive / status ----

    @Test
    void ownerCanListOrganizationAgents() throws Exception {
        String ownerToken = registerAndLogin("lister" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "List Org");
        createAgent(ownerToken, org.id(), "Agent One");
        createAgent(ownerToken, org.id(), "Agent Two");

        assertThat(listAgents(ownerToken, org.id())).hasSize(2);
    }

    @Test
    void ownerCanGetAgent() throws Exception {
        String ownerToken = registerAndLogin("getter" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Get Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Gettable Agent");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(agent.id().toString()));
    }

    @Test
    void ownerCanUpdateAgent() throws Exception {
        String ownerToken = registerAndLogin("updater" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Update Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Original Name");

        UpdateAgentRequest update = new UpdateAgentRequest(
                "Updated Name", "new desc", "New prompt", LlmProviderType.OPENAI, "gpt-5", 1.2, 2048);
        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Name"))
                .andExpect(jsonPath("$.provider").value("OPENAI"))
                .andExpect(jsonPath("$.model").value("gpt-5"))
                .andExpect(jsonPath("$.temperature").value(1.2))
                .andExpect(jsonPath("$.maxTokens").value(2048));
    }

    @Test
    void deleteArchivesAgentRatherThanHardDeleting() throws Exception {
        String ownerToken = registerAndLogin("archiver" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Archive Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Soon Archived Agent");

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    void statusEndpointUpdatesStatusAndListFiltersByIt() throws Exception {
        String ownerToken = registerAndLogin("statususer" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Status Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Status Agent");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentStatusRequest(AgentStatus.INACTIVE))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("status", "INACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    // ---- Production Hardening Phase 6: ARCHIVED is a terminal status ----

    @Test
    void archivedAgentCannotBeReactivatedViaStatusEndpoint() throws Exception {
        String ownerToken = registerAndLogin("archterminal" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Archive Terminal Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Terminal Agent");

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentStatusRequest(AgentStatus.ACTIVE))))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
    }

    @Test
    void archivedAgentCannotTransitionToAnyOtherStatus() throws Exception {
        String ownerToken = registerAndLogin("archterminal2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Archive Terminal Org 2");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Terminal Agent 2");

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentStatusRequest(AgentStatus.INACTIVE))))
                .andExpect(status().isConflict());
    }

    // ---- non-member rejection ----

    @Test
    void nonMemberCannotCreateAgent() throws Exception {
        String ownerToken = registerAndLogin("owner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Create Org");
        String strangerToken = registerAndLogin("stranger" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Intruder Agent"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonMemberCannotListAgents() throws Exception {
        String ownerToken = registerAndLogin("owner3" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded List Org");
        createAgent(ownerToken, org.id(), "Hidden Agent");
        String strangerToken = registerAndLogin("stranger2" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonMemberCannotGetAgent() throws Exception {
        String ownerToken = registerAndLogin("owner4" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Get Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Hidden Gettable Agent");
        String strangerToken = registerAndLogin("stranger3" + UUID.randomUUID(), "password123");

        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonMemberCannotUpdateAgent() throws Exception {
        String ownerToken = registerAndLogin("owner5" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Update Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Hidden Updatable Agent");
        String strangerToken = registerAndLogin("stranger4" + UUID.randomUUID(), "password123");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest("Hijacked"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void nonMemberCannotDeleteAgent() throws Exception {
        String ownerToken = registerAndLogin("owner6" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Guarded Delete Org");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Hidden Deletable Agent");
        String strangerToken = registerAndLogin("stranger5" + UUID.randomUUID(), "password123");

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + strangerToken))
                .andExpect(status().isNotFound());
    }

    // ---- cross-tenant isolation ----

    @Test
    void crossTenantAgentAccessIsBlocked() throws Exception {
        String ownerAToken = registerAndLogin("ownerA" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Org A");
        createAgent(ownerAToken, orgA.id(), "Agent A");

        String ownerBToken = registerAndLogin("ownerB" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Org B");
        AgentResponse agentB = createAgent(ownerBToken, orgB.id(), "Agent B");

        // owner of org A has no membership in org B -> must not reach Agent B via org B's own id
        mockMvc.perform(get("/api/organizations/" + orgB.id() + "/agents/" + agentB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantUuidManipulationIsBlocked() throws Exception {
        String ownerAToken = registerAndLogin("ownerA2" + UUID.randomUUID(), "password123");
        OrganizationResponse orgA = createOrganization(ownerAToken, "Org A2");

        String ownerBToken = registerAndLogin("ownerB2" + UUID.randomUUID(), "password123");
        OrganizationResponse orgB = createOrganization(ownerBToken, "Org B2");
        AgentResponse agentB = createAgent(ownerBToken, orgB.id(), "Agent B2");

        // owner of org A IS a real member (of org A) but substitutes Agent B's UUID under org A's own path
        mockMvc.perform(get("/api/organizations/" + orgA.id() + "/agents/" + agentB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/organizations/" + orgA.id() + "/agents/" + agentB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest("Stolen"))))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/organizations/" + orgA.id() + "/agents/" + agentB.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isNotFound());
    }

    // ---- RBAC per role ----

    @Test
    void viewerCannotCreateOrUpdateAgent() throws Exception {
        String ownerToken = registerAndLogin("owner7" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Viewer Org");
        AgentResponse existingAgent = createAgent(ownerToken, org.id(), "Existing Agent");
        String viewerToken = addMemberWithRole(ownerToken, org.id(), "viewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Viewer's Agent"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + existingAgent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest("Renamed"))))
                .andExpect(status().isForbidden());

        // but VIEWER can read
        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + existingAgent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());
    }

    @Test
    void memberCanCreateAndUpdateAgent() throws Exception {
        String ownerToken = registerAndLogin("owner8" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Member Org");
        String memberToken = addMemberWithRole(ownerToken, org.id(), "member" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Member's Agent"))))
                .andExpect(status().isCreated())
                .andReturn();
        AgentResponse created =
                objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest("Renamed by Member"))))
                .andExpect(status().isOk());
    }

    @Test
    void adminCanManageAgents() throws Exception {
        String ownerToken = registerAndLogin("owner9" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Admin Org");
        String adminToken = addMemberWithRole(ownerToken, org.id(), "admin" + UUID.randomUUID(), "ADMIN");

        MvcResult result = mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Admin's Agent"))))
                .andExpect(status().isCreated())
                .andReturn();
        AgentResponse created =
                objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isNoContent());
    }

    // ---- archived organization ----

    @Test
    void archivedOrganizationCannotCreateAgent() throws Exception {
        String ownerToken = registerAndLogin("archowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "To Be Archived Org");
        mockMvc.perform(delete("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validCreateRequest("Too Late Agent"))))
                .andExpect(status().isConflict());
    }

    @Test
    void archivedOrganizationCannotModifyAgent() throws Exception {
        String ownerToken = registerAndLogin("archowner2" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "To Be Archived Org 2");
        AgentResponse agent = createAgent(ownerToken, org.id(), "Pre-archive Agent");

        mockMvc.perform(delete("/api/organizations/" + org.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateRequest("Nope"))))
                .andExpect(status().isConflict());

        // reads still work against an archived organization
        mockMvc.perform(get("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/organizations/" + UUID.randomUUID() + "/agents"))
                .andExpect(status().isUnauthorized());
    }
}
