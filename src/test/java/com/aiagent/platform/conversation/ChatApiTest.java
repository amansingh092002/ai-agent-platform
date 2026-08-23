package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.agent.dto.UpdateAgentStatusRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionRequest;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderException;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
 * Real Spring context, real Postgres (matching this project's established test style), but
 * {@link AnthropicLlmProvider} is replaced with a Mockito mock -- no real, paid provider call
 * is ever made. The public chat endpoint is called with NO {@code Authorization} header
 * anywhere in this file, proving a SaaS user account is never required.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ChatApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;

    @BeforeEach
    void stubProviderType() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
    }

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

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name, String systemPrompt) throws Exception {
        CreateAgentRequest request = new CreateAgentRequest(
                name, "test agent", systemPrompt, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private void persistQuota(UUID organizationId, long monthlyTokenLimit, int monthlyRequestLimit) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(monthlyTokenLimit);
        quota.setMonthlyRequestLimit(monthlyRequestLimit);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);
    }

    private LlmCompletionResponse canned(String text) {
        return new LlmCompletionResponse(text, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    /** Full happy-path fixture: an authenticated owner, an org with a generous quota, and one ACTIVE agent. Returns the agent, ready for anonymous public chat calls. */
    private AgentResponse setUpAgentWithQuota(String slug) throws Exception {
        String ownerToken = registerAndLogin("owner-" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        return createAgent(ownerToken, org.id(), "Agent " + slug, "You are a helpful assistant for " + slug + ".");
    }

    private ChatResponse chat(UUID agentId, UUID conversationId, String message) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/public/agents/" + agentId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(conversationId, message))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);
    }

    @Test
    void anonymousVisitorCanStartConversationWithoutAnyAuthorizationHeader() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("start");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("Hello, how can I help?"));

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi there"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").exists())
                .andExpect(jsonPath("$.message.role").value("ASSISTANT"))
                .andExpect(jsonPath("$.message.content").value("Hello, how can I help?"))
                .andExpect(jsonPath("$.message.id").exists())
                .andExpect(jsonPath("$.message.createdAt").exists());
    }

    @Test
    void anonymousVisitorCanContinueConversationAndConversationIdStaysStable() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("continue");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("First reply")).thenReturn(canned("Second reply"));

        ChatResponse first = chat(UUID.fromString(agent.id().toString()), null, "First message");
        ChatResponse second = chat(agent.id(), first.conversationId(), "Second message");

        assertThat(second.conversationId()).isEqualTo(first.conversationId());
        assertThat(second.message().content()).isEqualTo("Second reply");
    }

    @Test
    void userAndAssistantMessagesArePersisted() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("persist");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("Persisted reply"));

        ChatResponse response = chat(agent.id(), null, "Please remember this");

        List<ConversationMessage> messages = conversationMessageRepository
                .findByConversationIdOrderBySequenceNumberAsc(response.conversationId());
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).getRole()).isEqualTo(ConversationMessageRole.USER);
        assertThat(messages.get(0).getContent()).isEqualTo("Please remember this");
        assertThat(messages.get(1).getRole()).isEqualTo(ConversationMessageRole.ASSISTANT);
        assertThat(messages.get(1).getContent()).isEqualTo("Persisted reply");
        assertThat(messages.get(1).getTokenCount()).isEqualTo(5);
    }

    @Test
    void systemPromptIsSentToProvider() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("sysprompt");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("ok"));

        chat(agent.id(), null, "Hello");

        ArgumentCaptor<LlmCompletionRequest> captor = ArgumentCaptor.forClass(LlmCompletionRequest.class);
        verify(anthropicLlmProvider).complete(captor.capture());
        assertThat(captor.getValue().systemPrompt()).isEqualTo("You are a helpful assistant for sysprompt.");
    }

    @Test
    void conversationHistoryIsSentToProviderOnSubsequentMessages() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("history");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("First reply")).thenReturn(canned("Second reply"));

        ChatResponse first = chat(agent.id(), null, "First message");
        chat(agent.id(), first.conversationId(), "Second message");

        ArgumentCaptor<LlmCompletionRequest> captor = ArgumentCaptor.forClass(LlmCompletionRequest.class);
        verify(anthropicLlmProvider, org.mockito.Mockito.times(2)).complete(captor.capture());
        LlmCompletionRequest secondRequest = captor.getAllValues().get(1);

        assertThat(secondRequest.messages()).hasSize(3); // first user + first assistant (history) + new user message
        assertThat(secondRequest.messages().get(0).content()).isEqualTo("First message");
        assertThat(secondRequest.messages().get(1).content()).isEqualTo("First reply");
        assertThat(secondRequest.messages().get(2).content()).isEqualTo("Second message");
    }

    @Test
    void inactiveAgentIsRejected() throws Exception {
        String ownerToken = registerAndLogin("inactiveowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Inactive Org");
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Inactive Agent", "You are helpful.");

        mockMvc.perform(patch("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentStatusRequest(AgentStatus.INACTIVE))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isConflict());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void archivedAgentIsRejected() throws Exception {
        String ownerToken = registerAndLogin("archivedowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Archived Agent Org");
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Archived Agent", "You are helpful.");

        mockMvc.perform(delete("/api/organizations/" + org.id() + "/agents/" + agent.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isConflict());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void nonexistentAgentReturnsNotFound() throws Exception {
        mockMvc.perform(post("/api/public/agents/" + UUID.randomUUID() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossAgentConversationAccessReturnsNotFound() throws Exception {
        AgentResponse agentA = setUpAgentWithQuota("crossagent-a");
        AgentResponse agentB = setUpAgentWithQuota("crossagent-b");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("reply"));

        ChatResponse started = chat(agentA.id(), null, "Hello agent A");

        mockMvc.perform(post("/api/public/agents/" + agentB.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(started.conversationId(), "Hijack attempt"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossTenantConversationAccessReturnsNotFound() throws Exception {
        AgentResponse agentOrgA = setUpAgentWithQuota("crosstenant-a");
        AgentResponse agentOrgB = setUpAgentWithQuota("crosstenant-b");
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("reply"));

        ChatResponse started = chat(agentOrgA.id(), null, "Hello from org A");

        // different agent AND different organization entirely
        mockMvc.perform(post("/api/public/agents/" + agentOrgB.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(started.conversationId(), "Cross tenant"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void quotaExceededReturns429AndProviderIsNeverCalled() throws Exception {
        String ownerToken = registerAndLogin("quotaowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Quota Org");
        persistQuota(org.id(), 1_000_000L, 0); // zero requests allowed -> immediately exceeded
        AgentResponse agent = createAgent(ownerToken, org.id(), "Quota Agent", "You are helpful.");

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("LLM_QUOTA_EXCEEDED"));

        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void providerFailureReturnsBadGatewayAndPersistsNoMessages() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("providerfail");
        when(anthropicLlmProvider.complete(any()))
                .thenThrow(new LlmProviderException(LlmProviderType.ANTHROPIC, "simulated failure"));

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isBadGateway());

        // no conversationId was ever returned to the client, so there is nothing to look messages up
        // by from the client's perspective -- but internally, no message rows should exist anywhere
        // for any conversation created during this test's fixture setup.
        long totalMessages = conversationMessageRepository.count();
        assertThat(totalMessages).isZero();
    }

    @Test
    void malformedBlankMessageIsRejectedWithBadRequest() throws Exception {
        AgentResponse agent = setUpAgentWithQuota("blankmsg");

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, ""))))
                .andExpect(status().isBadRequest());
        verify(anthropicLlmProvider, never()).complete(any());
    }
}
