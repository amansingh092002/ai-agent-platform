package com.aiagent.platform.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.memory.dto.AgentMemoryResponse;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.List;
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
import tools.jackson.databind.type.TypeFactory;

/**
 * Full HTTP-level coverage of {@link MemoryController} -- real Spring context, real Postgres,
 * real RBAC. Covers the phase's explicit security checklist: cross-tenant memory access, forged
 * agent/organization ids, and unauthorized deletion.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemoryApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private MemoryService memoryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** See {@code CalendarConnectionApiTest}'s identical cleanup for why this is needed: {@code rate_limit_counters} is shared across every test class in one {@code mvn test} run, and {@code @AfterEach} here runs inside this class's own {@code @Transactional} rollback unless ended first. */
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
        String ownerToken = registerAndLogin("memowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Memory Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Memory Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    @Test
    void listingMemoriesReturnsWhatWasSavedForThatAgent() throws Exception {
        Fixture fx = setUp("list");
        memoryService.saveMemory(fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        List<AgentMemoryResponse> memories = objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, AgentMemoryResponse.class));

        assertThat(memories).hasSize(1);
        assertThat(memories.get(0).key()).isEqualTo("budget");
        assertThat(memories.get(0).value()).isEqualTo("80 lakh");
    }

    @Test
    void anyActiveMemberCanListMemories() throws Exception {
        Fixture fx = setUp("memberlist");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "memomember" + UUID.randomUUID(), "MEMBER");
        memoryService.saveMemory(fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk());
    }

    @Test
    void deletingAMemoryRemovesItAndOwnerCanDoIt() throws Exception {
        Fixture fx = setUp("delete");
        MemoryUpsertResult saved = memoryService.saveMemory(
                fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories/" + saved.memory().getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        List<AgentMemoryResponse> memories = objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, AgentMemoryResponse.class));
        assertThat(memories).isEmpty();
    }

    @Test
    void aViewerCannotDeleteAMemory_rbacEnforced() throws Exception {
        // AGENT_MANAGE (reused for memory deletion, matching every other agent-configuration
        // write in this codebase) is granted to OWNER/ADMIN/MEMBER but not VIEWER (see V2) --
        // VIEWER is the role that actually exercises the "lacks AGENT_MANAGE" denied path.
        Fixture fx = setUp("viewerdelete");
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "memoviewerdel" + UUID.randomUUID(), "VIEWER");
        MemoryUpsertResult saved = memoryService.saveMemory(
                fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories/" + saved.memory().getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aNonMemberCannotListOrDeleteMemories() throws Exception {
        Fixture fx = setUp("nonmember");
        String outsiderToken = registerAndLogin("memooutsider" + UUID.randomUUID());
        MemoryUpsertResult saved = memoryService.saveMemory(
                fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories/" + saved.memory().getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMemoryIdBelongingToAnotherOrganizationIsRejectedAsNotFoundNeverCrossTenantDeleted() throws Exception {
        Fixture org1 = setUp("cross1");
        Fixture org2 = setUp("cross2");
        MemoryUpsertResult saved = memoryService.saveMemory(
                org1.org().id(), org1.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        // org2's owner tries to delete org1's memory by forging org1's own organizationId/agentId in the path,
        // but authenticates with their OWN (org2) token -- must be rejected before ever reaching org1's data.
        mockMvc.perform(delete("/api/organizations/" + org1.org().id() + "/agents/" + org1.agent().id() + "/memories/" + saved.memory().getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + org2.ownerToken()))
                .andExpect(status().isNotFound());

        assertThat(memoryService.retrieveForSubject(org1.agent().id(), MemorySubjectRef.webVisitor("v1"))).hasSize(1);
    }

    @Test
    void aForgedAgentIdFromADifferentOrganizationIsRejectedAsNotFound() throws Exception {
        Fixture org1 = setUp("forgedagent1");
        Fixture org2 = setUp("forgedagent2");
        MemoryUpsertResult saved = memoryService.saveMemory(
                org1.org().id(), org1.agent().id(), MemorySubjectRef.webVisitor("v1"), MemoryType.PREFERENCE, "budget", "80 lakh");

        // org1's own owner, but naming org2's agentId under org1's organizationId in the path.
        mockMvc.perform(delete("/api/organizations/" + org1.org().id() + "/agents/" + org2.agent().id() + "/memories/" + saved.memory().getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + org1.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingAnUnknownMemoryIdReturnsNotFound() throws Exception {
        Fixture fx = setUp("unknown");

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories/" + UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listResponseNeverExposesTheUnderlyingVisitorSubjectId() throws Exception {
        Fixture fx = setUp("nosubject");
        memoryService.saveMemory(fx.org().id(), fx.agent().id(), MemorySubjectRef.webVisitor("visitor-secret-123"), MemoryType.PREFERENCE, "budget", "80 lakh");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/memories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("visitor-secret-123");
    }
}
