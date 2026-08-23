package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.knowledge.EmbeddingProviderType;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateAgentKnowledgeBasesRequest;
import com.aiagent.platform.knowledge.embedding.EmbeddingProvider;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionRequest;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * Isolated into its own file (rather than added to {@link ChatRagIntegrationTest}) because it is
 * the one test in this phase that needs {@link EmbeddingProvider} itself mocked to fail --
 * keeping it separate means this simulated outage can never leak into any other test's context.
 * Proves {@code ChatService}'s documented graceful-degradation behavior: a knowledge-retrieval
 * failure (e.g. the embedding provider is unreachable) never fails the chat request itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ChatRagRetrievalFailureApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;

    @MockitoBean
    private EmbeddingProvider embeddingProvider;

    @Test
    void aFailingEmbeddingProviderDoesNotBreakChatItJustProceedsWithoutGroundedContext() throws Exception {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
        when(embeddingProvider.getProviderType()).thenReturn(EmbeddingProviderType.LOCAL);
        when(embeddingProvider.getModel()).thenReturn("failing-test-model");
        when(embeddingProvider.generateEmbedding(any())).thenThrow(new RuntimeException("simulated embedding outage"));
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("ok", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        String ownerToken = registerAndLogin("ragdegraded" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Degraded Org");
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id());
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id());
        attachKnowledgeBase(ownerToken, org.id(), agent.id(), kb.id());

        // Attaching a KB whose embedding provider is now broken must not fail the chat request --
        // it should proceed exactly like an agent with no knowledge bases at all.
        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isOk());

        ArgumentCaptor<LlmCompletionRequest> captor = ArgumentCaptor.forClass(LlmCompletionRequest.class);
        verify(anthropicLlmProvider).complete(captor.capture());
        assertThat(captor.getValue().systemPrompt()).isEqualTo("You are helpful.");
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

    private void persistQuota(UUID organizationId) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(1_000_000L);
        quota.setMonthlyRequestLimit(1000);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAgentRequest(
                                "Degraded Agent", "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("Degraded KB", null))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private void attachKnowledgeBase(String accessToken, UUID organizationId, UUID agentId, UUID knowledgeBaseId) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(knowledgeBaseId)))))
                .andExpect(status().isOk());
    }
}
