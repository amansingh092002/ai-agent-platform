package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentStatusRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Covers the AI Employee Builder's authenticated "Test" step (Phase R3) -- see {@link
 * AgentTestChatService}'s Javadoc for why this is a separate, organization-scoped endpoint from
 * the public {@link ChatController}, reusing the exact same {@link ChatService} pipeline via its
 * existing {@code dryRun} overload.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AgentTestChatApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;

    @BeforeEach
    void stubProviderType() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
    }

    private String registerAndLogin(String username, String password) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(username, username + "@example.com", password))))
                .andExpect(status().isCreated());
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class).accessToken();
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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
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

    private void persistQuota(UUID organizationId, long monthlyTokenLimit, int monthlyRequestLimit) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(monthlyTokenLimit);
        quota.setMonthlyRequestLimit(monthlyRequestLimit);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name, String systemPrompt) throws Exception {
        CreateAgentRequest request =
                new CreateAgentRequest(name, "test agent", systemPrompt, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private LlmCompletionResponse canned(String text) {
        return new LlmCompletionResponse(text, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    private record Fixture(String ownerToken, OrganizationResponse organization, AgentResponse agent) {
    }

    private Fixture setUpAgentWithQuota(String slug) throws Exception {
        String ownerToken = registerAndLogin("owner-" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Agent " + slug, "You are a helpful assistant for " + slug + ".");
        return new Fixture(ownerToken, org, agent);
    }

    private MvcResult testChat(String token, UUID organizationId, UUID agentId, UUID conversationId, String message) throws Exception {
        return mockMvc
                .perform(post("/api/organizations/" + organizationId + "/agents/" + agentId + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(conversationId, message))))
                .andReturn();
    }

    @Test
    void theOwnerWhoCreatedTheAgentCanTestItAndGetsARealRuntimeResponse() throws Exception {
        Fixture fixture = setUpAgentWithQuota("owner-test");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("Hi! How can I help?"));

        MvcResult result = testChat(fixture.ownerToken(), fixture.organization().id(), fixture.agent().id(), null, "Hello");

        objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString())
                .contains("\"state\":\"COMPLETED\"")
                .contains("Hi! How can I help?");
    }

    @Test
    void testChatRequiresAuthentication() throws Exception {
        Fixture fixture = setUpAgentWithQuota("noauth");

        mockMvc.perform(post("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/test-chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isUnauthorized());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void aMemberOfADifferentOrganizationCannotTestAnotherOrganizationsAgent() throws Exception {
        Fixture orgA = setUpAgentWithQuota("crosstenant-a");
        Fixture orgB = setUpAgentWithQuota("crosstenant-b");

        // orgB's own token, but pointed at orgA's real agent id nested under orgB's own organization path
        mockMvc.perform(post("/api/organizations/" + orgB.organization().id() + "/agents/" + orgA.agent().id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + orgB.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hijack attempt"))))
                .andExpect(status().isNotFound());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void aCallerWhoIsNotAMemberOfTheOrganizationAtAllCannotTestItsAgent() throws Exception {
        Fixture fixture = setUpAgentWithQuota("outsider");
        String outsiderToken = registerAndLogin("outsider" + UUID.randomUUID(), "password123");

        mockMvc.perform(post("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isNotFound());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void aViewerWithoutAgentManagePermissionCannotTestChat() throws Exception {
        Fixture fixture = setUpAgentWithQuota("viewer");
        String viewerToken = addMemberWithRole(fixture.ownerToken(), fixture.organization().id(), "viewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(post("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isForbidden());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void nonexistentAgentReturnsNotFound() throws Exception {
        String ownerToken = registerAndLogin("noagentowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "No Agent Org");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents/" + UUID.randomUUID() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void anInactiveAgentIsRejectedJustLikeRealCustomerChat() throws Exception {
        Fixture fixture = setUpAgentWithQuota("inactive");
        mockMvc.perform(patch("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentStatusRequest(AgentStatus.INACTIVE))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isConflict());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void testMessagesAreRealRuntimeCallsAndArePersistedLikeAnyOtherConversation() throws Exception {
        Fixture fixture = setUpAgentWithQuota("persist");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("Persisted test reply"));

        MvcResult result = testChat(fixture.ownerToken(), fixture.organization().id(), fixture.agent().id(), null, "Please remember this");
        ChatResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);

        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(response.conversationId()))
                .hasSize(2);
    }

    @Test
    void malformedBlankMessageIsRejectedWithBadRequest() throws Exception {
        Fixture fixture = setUpAgentWithQuota("blank");

        mockMvc.perform(post("/api/organizations/" + fixture.organization().id() + "/agents/" + fixture.agent().id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fixture.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, ""))))
                .andExpect(status().isBadRequest());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void quotaExceededReturns429JustLikeRealCustomerChat() throws Exception {
        String ownerToken = registerAndLogin("quotaowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Org");
        persistQuota(org.id(), 1_000_000L, 0);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Quota Agent", "You are helpful.");

        mockMvc.perform(post("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/test-chat")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("LLM_QUOTA_EXCEEDED"));
        verify(anthropicLlmProvider, never()).complete(any());
    }
}
