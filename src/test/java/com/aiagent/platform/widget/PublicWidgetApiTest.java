package com.aiagent.platform.widget;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.widget.dto.UpdateWidgetConfigRequest;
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
 * Real Spring context, real Postgres, {@link AnthropicLlmProvider} replaced with a Mockito mock
 * -- same style as {@code ChatApiTest}. Every request here carries no {@code Authorization}
 * header, proving the widget runtime never needs a platform account.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PublicWidgetApiTest {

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

    private OrganizationResponse createOrganization(String accessToken, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    private AgentResponse createAgent(String accessToken, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request = new CreateAgentRequest(
                name, "A helpful assistant", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 1024);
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

    private UUID configureWidget(
            String ownerToken, UUID organizationId, UUID agentId, boolean enabled, String allowedOrigins)
            throws Exception {
        UpdateWidgetConfigRequest update = new UpdateWidgetConfigRequest(
                "Chat with us", "Welcome!", WidgetLauncherPosition.BOTTOM_RIGHT, "#4F46E5", "Type a message...", null,
                allowedOrigins);
        MvcResult result = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .patch("/api/organizations/" + organizationId + "/agents/" + agentId + "/widget")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andReturn();
        UUID publicId =
                UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("publicId").asText());

        if (enabled) {
            mockMvc.perform(post("/api/organizations/" + organizationId + "/agents/" + agentId + "/widget/enable")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                    .andExpect(status().isOk());
        }
        return publicId;
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgentWithQuota(String slug) throws Exception {
        String ownerToken = registerAndLogin("pubwidgetowner" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Public Widget Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Public Widget Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private LlmCompletionResponse canned(String text) {
        return new LlmCompletionResponse(text, LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    // ---- public config lookup ----

    @Test
    void enabledWidgetConfigIsPubliclyReadable() throws Exception {
        Fixture fx = setUpAgentWithQuota("configok");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicId").value(publicId.toString()))
                .andExpect(jsonPath("$.title").value("Chat with us"))
                .andExpect(jsonPath("$.welcomeMessage").value("Welcome!"))
                .andExpect(jsonPath("$.launcherPosition").value("BOTTOM_RIGHT"))
                .andExpect(jsonPath("$.themeColor").value("#4F46E5"));
    }

    @Test
    void publicConfigResponseNeverLeaksPrivateAgentOrOrganizationData() throws Exception {
        Fixture fx = setUpAgentWithQuota("noleak");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agentId").doesNotExist())
                .andExpect(jsonPath("$.organizationId").doesNotExist())
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.enabled").doesNotExist())
                .andExpect(jsonPath("$.allowedOrigins").doesNotExist())
                .andExpect(jsonPath("$.systemPrompt").doesNotExist())
                .andExpect(jsonPath("$.provider").doesNotExist())
                .andExpect(jsonPath("$.model").doesNotExist());
    }

    @Test
    void disabledWidgetConfigReturnsNotFound() throws Exception {
        Fixture fx = setUpAgentWithQuota("disabled");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), false, null);

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config")).andExpect(status().isNotFound());
    }

    @Test
    void unknownPublicWidgetIdReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/public/widgets/" + UUID.randomUUID() + "/config"))
                .andExpect(status().isNotFound());
    }

    @Test
    void malformedPublicWidgetIdReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/public/widgets/not-a-uuid/config")).andExpect(status().isBadRequest());
    }

    // ---- domain restriction ----

    @Test
    void configuredOriginIsAllowedThroughTheAllowlist() throws Exception {
        Fixture fx = setUpAgentWithQuota("originok");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, "https://allowed.example.com");

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config").header(HttpHeaders.ORIGIN, "https://allowed.example.com"))
                .andExpect(status().isOk());
    }

    @Test
    void unlistedOriginIsRejectedWhenAllowlistIsConfigured() throws Exception {
        Fixture fx = setUpAgentWithQuota("originbad");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, "https://allowed.example.com");

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config").header(HttpHeaders.ORIGIN, "https://evil.example.com"))
                .andExpect(status().isForbidden());
    }

    @Test
    void noAllowlistMeansAnyOriginIsAccepted() throws Exception {
        Fixture fx = setUpAgentWithQuota("originopen");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);

        mockMvc.perform(get("/api/public/widgets/" + publicId + "/config").header(HttpHeaders.ORIGIN, "https://anywhere.example.com"))
                .andExpect(status().isOk());
    }

    // ---- chat ----

    @Test
    void widgetChatDelegatesToExistingChatServiceAndReturnsAnAssistantReply() throws Exception {
        Fixture fx = setUpAgentWithQuota("chatok");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("Hello from the widget!"));

        mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").exists())
                .andExpect(jsonPath("$.message.role").value("ASSISTANT"))
                .andExpect(jsonPath("$.message.content").value("Hello from the widget!"));
    }

    @Test
    void disabledWidgetChatReturnsNotFoundAndNeverCallsTheProvider() throws Exception {
        Fixture fx = setUpAgentWithQuota("chatdisabled");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), false, null);

        mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi"))))
                .andExpect(status().isNotFound());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void unknownPublicWidgetIdChatReturnsNotFound() throws Exception {
        mockMvc.perform(post("/api/public/widgets/" + UUID.randomUUID() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi"))))
                .andExpect(status().isNotFound());
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void widgetChatUsesTheExistingQuotaLogicAndReturns429WhenExceeded() throws Exception {
        String ownerToken = registerAndLogin("widgetquotaowner" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Widget Quota Org");
        persistQuota(org.id(), 1_000_000L, 0); // zero requests allowed -> immediately exceeded
        AgentResponse agent = createAgent(ownerToken, org.id(), "Widget Quota Agent");
        UUID publicId = configureWidget(ownerToken, org.id(), agent.id(), true, null);

        mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("LLM_QUOTA_EXCEEDED"));
        verify(anthropicLlmProvider, never()).complete(any());
    }

    @Test
    void widgetChatConversationIdStaysStableAcrossMessages() throws Exception {
        Fixture fx = setUpAgentWithQuota("chatcontinue");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);
        when(anthropicLlmProvider.complete(any())).thenReturn(canned("First")).thenReturn(canned("Second"));

        MvcResult firstResult = mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "First message"))))
                .andExpect(status().isOk())
                .andReturn();
        UUID conversationId = UUID.fromString(
                objectMapper.readTree(firstResult.getResponse().getContentAsString()).get("conversationId").asText());

        mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(conversationId, "Second message"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conversationId.toString()))
                .andExpect(jsonPath("$.message.content").value("Second"));
    }

    @Test
    void widgetChatRejectsBlankMessage() throws Exception {
        Fixture fx = setUpAgentWithQuota("chatblank");
        UUID publicId = configureWidget(fx.ownerToken(), fx.org().id(), fx.agent().id(), true, null);

        mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, ""))))
                .andExpect(status().isBadRequest());
        verify(anthropicLlmProvider, never()).complete(any());
    }
}
