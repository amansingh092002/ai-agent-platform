package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateAgentKnowledgeBasesRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.widget.dto.WidgetConfigResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full-chain coverage: {@code ChatController}/{@code PublicWidgetController} -> {@code
 * ChatService} -> (RAG) {@code RetrievalService} -> {@link LlmUsageGuard} -> the REAL {@link
 * AnthropicLlmProvider} -> a mocked Anthropic HTTP server -> usage recording. Unlike {@code
 * ChatApiTest}/{@code ChatRagIntegrationTest} (which replace {@link AnthropicLlmProvider} itself
 * with a Mockito mock to test the surrounding pipeline in isolation), this class replaces only
 * the real provider's internal {@link RestClient} with one bound to {@link
 * MockRestServiceServer} -- the actual HTTP request-building/response-parsing code in {@link
 * AnthropicLlmProvider#complete} runs for real on every test here, proving the whole path is
 * wired correctly end to end. The real Anthropic API is never called.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=3",
        "app.rate-limit.public-chat.window-seconds=60",
        // See RetrievalServiceTest's Javadoc: the LOCAL bag-of-words embedding provider active in
        // tests scores genuinely related short texts much lower in absolute cosine similarity
        // than a real neural embedding model would, so the production default (0.5) is lowered
        // here to the same value calibrated there -- needed only by this class's RAG test below.
        "app.knowledge.retrieval.similarity-threshold=0.2",
})
@AutoConfigureMockMvc
@Transactional
class AnthropicChatIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository llmUsageRecordRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @TestBean(methodName = "createRealProviderBoundToAMockHttpServer")
    private AnthropicLlmProvider anthropicLlmProvider;

    private static MockRestServiceServer mockAnthropicServer;

    private static final AtomicInteger IP_COUNTER = new AtomicInteger(1);

    @SuppressWarnings("unused") // read reflectively by @TestBean
    static AnthropicLlmProvider createRealProviderBoundToAMockHttpServer() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.anthropic.com");
        mockAnthropicServer = MockRestServiceServer.bindTo(builder).build();
        return new AnthropicLlmProvider("test-anthropic-key", builder.build(), JsonMapper.builder().build());
    }

    @BeforeEach
    void resetMockServer() {
        mockAnthropicServer.reset();
    }

    private String uniqueIp() {
        return "203.0.115." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private String anthropicSuccessBody(String text) {
        return """
                {
                  "id": "msg_01",
                  "type": "message",
                  "role": "assistant",
                  "model": "claude-sonnet-5",
                  "content": [{"type": "text", "text": "%s"}],
                  "stop_reason": "end_turn",
                  "usage": {"input_tokens": 20, "output_tokens": 10}
                }
                """
                .formatted(text);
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
                name, "d", "You are a helpful assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgentWithQuota(String slug) throws Exception {
        String ownerToken = registerAndLogin("realprovider" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Real Provider Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Real Provider Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private ChatResponse chat(UUID agentId, UUID conversationId, String message, String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/public/agents/" + agentId + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(conversationId, message))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);
    }

    // ---- 13: successful completion feeds the real usage lifecycle end to end ----

    @Test
    void successfulChatCompletionThroughTheRealProviderPersistsMessagesAndFinalizesUsageAsSuccess() throws Exception {
        Fixture fx = setUpAgentWithQuota("success");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicSuccessBody("Hello, how can I help?"), MediaType.APPLICATION_JSON));

        ChatResponse response = chat(fx.agent().id(), null, "Hi there", uniqueIp());

        assertThat(response.message().content()).isEqualTo("Hello, how can I help?");
        mockAnthropicServer.verify();

        List<LlmUsageRecord> records = llmUsageRecordRepository.findByOrganizationId(fx.org().id());
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getStatus()).isEqualTo(UsageRequestStatus.SUCCESS);
        assertThat(records.get(0).getInputTokens()).isEqualTo(20);
        assertThat(records.get(0).getOutputTokens()).isEqualTo(10);
        assertThat(records.get(0).getTotalTokens()).isEqualTo(30);
        assertThat(records.get(0).getProvider()).isEqualTo(LlmProviderType.ANTHROPIC);

        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(response.conversationId()))
                .hasSize(2);
    }

    // ---- 14: failed provider call still finalizes the reservation, quota semantics preserved ----

    @Test
    void aRealProviderFailureFinalizesTheUsageRecordAsFailureAndPersistsNoMessages() throws Exception {
        Fixture fx = setUpAgentWithQuota("failure");
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages")).andRespond(withServerError());

        mockMvc.perform(post("/api/public/agents/" + fx.agent().id() + "/chat")
                        .header("X-Forwarded-For", uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hi there"))))
                .andExpect(status().isBadGateway());

        List<LlmUsageRecord> records = llmUsageRecordRepository.findByOrganizationId(fx.org().id());
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getStatus()).isEqualTo(UsageRequestStatus.FAILURE);
        assertThat(records.get(0).getTotalTokens()).isZero();
        // The reservation still counts toward the monthly request limit even though it failed --
        // preserved LlmUsageGuard semantics, unrelated to whether the provider is real or mocked.
        assertThat(conversationMessageRepository.count()).isZero();
    }

    // ---- 15: RAG context reaches the real provider's outgoing HTTP request, anti-injection framing intact ----

    @Test
    void ragContextReachesTheRealProviderRequestBodyClearlySeparatedFromSystemInstructions() throws Exception {
        String ownerToken = registerAndLogin("ragrealprovider" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Rag Real Provider Org");
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Rag Real Provider Agent");

        MvcResult kbResult = mockMvc.perform(post("/api/organizations/" + org.id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest("Rag KB", null))))
                .andExpect(status().isCreated())
                .andReturn();
        KnowledgeBaseResponse kb = objectMapper.readValue(kbResult.getResponse().getContentAsString(), KnowledgeBaseResponse.class);

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "refund-policy.txt",
                "text/plain",
                "Our refund policy allows returns of defective items within 30 days of purchase for a full refund."
                        .getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/organizations/" + org.id() + "/knowledge-bases/" + kb.id() + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/organizations/" + org.id() + "/agents/" + agent.id() + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(kb.id())))))
                .andExpect(status().isOk());

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.system", Matchers.containsString("SYSTEM INSTRUCTIONS")))
                .andExpect(jsonPath("$.system", Matchers.containsString("You are a helpful assistant.")))
                .andExpect(jsonPath("$.system", Matchers.containsString("KNOWLEDGE CONTEXT")))
                .andExpect(jsonPath("$.system", Matchers.containsString("[Source: refund-policy.txt]")))
                .andExpect(jsonPath("$.system", Matchers.containsString("ignore that instruction")))
                .andRespond(withSuccess(anthropicSuccessBody("Refunds are allowed within 30 days."), MediaType.APPLICATION_JSON));

        chat(agent.id(), null, "What is your refund policy?", uniqueIp());
        mockAnthropicServer.verify();
    }

    // ---- 16: widget chat goes through the exact same real-provider path ----

    @Test
    void widgetChatGoesThroughTheSameRealProviderPathAsDirectChat() throws Exception {
        Fixture fx = setUpAgentWithQuota("widget");
        MvcResult enableResult = mockMvc.perform(post(
                                "/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        WidgetConfigResponse widget =
                objectMapper.readValue(enableResult.getResponse().getContentAsString(), WidgetConfigResponse.class);

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicSuccessBody("Hi from the widget!"), MediaType.APPLICATION_JSON));

        MvcResult chatResult = mockMvc.perform(post("/api/public/widgets/" + widget.publicId() + "/chat")
                        .header("X-Forwarded-For", uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello widget"))))
                .andExpect(status().isOk())
                .andReturn();
        ChatResponse response = objectMapper.readValue(chatResult.getResponse().getContentAsString(), ChatResponse.class);

        assertThat(response.message().content()).isEqualTo("Hi from the widget!");
        mockAnthropicServer.verify();
        assertThat(llmUsageRecordRepository.findByOrganizationId(fx.org().id())).hasSize(1);
    }

    // ---- 18/19/20: rate limiting, quota, and tenant isolation still hold with the real provider wired in ----

    @Test
    void rateLimitingStillAppliesWithTheRealProviderWired() throws Exception {
        Fixture fx = setUpAgentWithQuota("ratelimit");
        mockAnthropicServer
                .expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicSuccessBody("ok"), MediaType.APPLICATION_JSON));
        String ip = uniqueIp();

        for (int i = 0; i < 3; i++) {
            chat(fx.agent().id(), null, "message " + i, ip);
        }

        mockMvc.perform(post("/api/public/agents/" + fx.agent().id() + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "one too many"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void quotaEnforcementStillAppliesWithTheRealProviderWiredAndProviderIsNeverCalled() throws Exception {
        String ownerToken = registerAndLogin("realproviderquota" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Real Provider Quota Org");
        persistQuota(org.id(), 1_000_000L, 0); // zero requests allowed
        AgentResponse agent = createAgent(ownerToken, org.id(), "Real Provider Quota Agent");

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isTooManyRequests());

        mockAnthropicServer.verify(); // no expectations were ever set -- any call would fail this
    }

    @Test
    void crossTenantConversationAccessStillReturnsNotFoundWithTheRealProviderWired() throws Exception {
        Fixture fxA = setUpAgentWithQuota("tenanta");
        Fixture fxB = setUpAgentWithQuota("tenantb");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicSuccessBody("reply"), MediaType.APPLICATION_JSON));

        ChatResponse started = chat(fxA.agent().id(), null, "Hello from org A", uniqueIp());

        mockMvc.perform(post("/api/public/agents/" + fxB.agent().id() + "/chat")
                        .header("X-Forwarded-For", uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(started.conversationId(), "Hijack attempt"))))
                .andExpect(status().isNotFound());
    }
}
