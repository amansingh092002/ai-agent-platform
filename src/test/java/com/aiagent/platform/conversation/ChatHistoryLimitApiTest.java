package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionRequest;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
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

/** Isolated from {@link ChatApiTest} specifically to override {@code app.chat.max-history-messages} to a small value, keeping the test fast (a handful of exchanges instead of 20+). */
@SpringBootTest(properties = "app.chat.max-history-messages=4")
@AutoConfigureMockMvc
@Transactional
class ChatHistoryLimitApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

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

    private ChatResponse chat(UUID agentId, UUID conversationId, String message) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/public/agents/" + agentId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(conversationId, message))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);
    }

    @Test
    void conversationHistoryIsBoundedByTheConfiguredLimit() throws Exception {
        String ownerToken = registerAndLogin("historylimit" + UUID.randomUUID(), "password123");
        MvcResult orgResult = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest("History Limit Org"))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationResponse org =
                objectMapper.readValue(orgResult.getResponse().getContentAsString(), OrganizationResponse.class);

        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(org.id());
        quota.setMonthlyTokenLimit(1_000_000L);
        quota.setMonthlyRequestLimit(1000);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);

        MvcResult agentResult = mockMvc.perform(post("/api/organizations/" + org.id() + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateAgentRequest(
                                "History Agent", "test", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024))))
                .andExpect(status().isCreated())
                .andReturn();
        AgentResponse agent =
                objectMapper.readValue(agentResult.getResponse().getContentAsString(), AgentResponse.class);

        when(anthropicLlmProvider.complete(any()))
                .thenAnswer(invocation -> new LlmCompletionResponse(
                        "reply", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        // 6 exchanges (12 messages total) against a limit of 4 -- history sent must never exceed 4
        UUID conversationId = null;
        for (int i = 1; i <= 6; i++) {
            ChatResponse response = chat(agent.id(), conversationId, "message " + i);
            conversationId = response.conversationId();
        }

        ArgumentCaptor<LlmCompletionRequest> captor = ArgumentCaptor.forClass(LlmCompletionRequest.class);
        Mockito.verify(anthropicLlmProvider, Mockito.times(6)).complete(captor.capture());

        LlmCompletionRequest lastRequest = captor.getAllValues().get(5);
        // history (4, the configured max) + the new user message = 5
        assertThat(lastRequest.messages()).hasSize(5);
        assertThat(lastRequest.messages().get(4).content()).isEqualTo("message 6");
    }
}
