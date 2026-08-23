package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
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
 * Full-chain tool-calling coverage: {@code ChatController}/{@code PublicWidgetController} ->
 * {@code ChatService} -> {@code AgentRuntime} -> {@link LlmUsageGuard} -> the REAL {@link
 * AnthropicLlmProvider} -> a mocked Anthropic HTTP server -> {@code ToolExecutor} -> the REAL
 * {@code KnowledgeSearchTool} -> real pgvector retrieval -> back through the same real provider
 * for a second round-trip -> final response. Lives in this package (like {@code
 * AnthropicChatIntegrationTest}, which this mirrors) so {@code @TestBean} can use {@link
 * AnthropicLlmProvider}'s package-private test constructor. The real Anthropic API is never
 * called.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=3",
        "app.rate-limit.public-chat.window-seconds=60",
        // See RetrievalServiceTest's Javadoc: the LOCAL bag-of-words embedding provider active in
        // tests scores genuinely related short texts much lower in absolute cosine similarity
        // than a real neural embedding model would, so the production default (0.5) is lowered
        // here to the same value calibrated there -- needed for KnowledgeSearchTool's own
        // retrieval calls to find anything in these tests.
        "app.knowledge.retrieval.similarity-threshold=0.2",
})
@AutoConfigureMockMvc
@Transactional
class ToolCallingChatIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository llmUsageRecordRepository;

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
        return "203.0.116." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private String anthropicTextResponse(String text) {
        return """
                {
                  "id": "msg_final",
                  "type": "message",
                  "role": "assistant",
                  "model": "claude-sonnet-5",
                  "content": [{"type": "text", "text": "%s"}],
                  "stop_reason": "end_turn",
                  "usage": {"input_tokens": 80, "output_tokens": 15}
                }
                """
                .formatted(text);
    }

    private String anthropicToolUseResponse(String toolCallId, String toolName, String argumentsJson) {
        return """
                {
                  "id": "msg_tool_use",
                  "type": "message",
                  "role": "assistant",
                  "model": "claude-sonnet-5",
                  "content": [{"type": "tool_use", "id": "%s", "name": "%s", "input": %s}],
                  "stop_reason": "tool_use",
                  "usage": {"input_tokens": 50, "output_tokens": 20}
                }
                """
                .formatted(toolCallId, toolName, argumentsJson);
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
                name, "d", "You are a helpful support assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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

    private KnowledgeBaseResponse createKnowledgeBase(String accessToken, UUID organizationId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateKnowledgeBaseRequest(name, null))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), KnowledgeBaseResponse.class);
    }

    private void uploadDocument(String accessToken, UUID organizationId, UUID knowledgeBaseId, String filename, String content)
            throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "text/plain", content.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/organizations/" + organizationId + "/knowledge-bases/" + knowledgeBaseId + "/documents")
                        .file(file)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isCreated());
    }

    private void attachKnowledgeBase(String accessToken, UUID organizationId, UUID agentId, UUID knowledgeBaseId) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateAgentKnowledgeBasesRequest(List.of(knowledgeBaseId)))))
                .andExpect(status().isOk());
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent, KnowledgeBaseResponse kb) {
    }

    private Fixture setUpAgentWithKnowledgeBase(String slug, String documentContent) throws Exception {
        String ownerToken = registerAndLogin("toolcalling" + slug + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Tool Calling Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Tool Calling Agent " + slug);
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id(), "Tool Calling KB " + slug);
        uploadDocument(ownerToken, org.id(), kb.id(), "policy.txt", documentContent);
        attachKnowledgeBase(ownerToken, org.id(), agent.id(), kb.id());
        return new Fixture(ownerToken, org, agent, kb);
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

    @Test
    void successfulToolCallLoopEndToEndProducesAGroundedFinalAnswerAndTwoUsageRecords() throws Exception {
        Fixture fx = setUpAgentWithKnowledgeBase(
                "success", "Our refund policy allows returns of defective items within 30 days for a full refund.");

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.tools[0].name").value("search_knowledge_base"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "search_knowledge_base", "{\"query\":\"refund policy\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[?(@.role=='assistant')]").exists())
                .andExpect(jsonPath("$.messages[2].role").value("user"))
                .andExpect(jsonPath("$.messages[2].content[0].type").value("tool_result"))
                .andExpect(jsonPath("$.messages[2].content[0].tool_use_id").value("toolu_01"))
                .andRespond(withSuccess(
                        anthropicTextResponse("Refunds are allowed within 30 days for defective items."), MediaType.APPLICATION_JSON));

        ChatResponse response = chat(fx.agent().id(), null, "What is your refund policy?", uniqueIp());

        assertThat(response.message().content()).isEqualTo("Refunds are allowed within 30 days for defective items.");
        mockAnthropicServer.verify();

        List<LlmUsageRecord> records = llmUsageRecordRepository.findByOrganizationId(fx.org().id());
        assertThat(records).hasSize(2);
        assertThat(records).allMatch(r -> r.getStatus() == UsageRequestStatus.SUCCESS);
        int totalTokens = records.stream().mapToInt(LlmUsageRecord::getTotalTokens).sum();
        assertThat(totalTokens).isEqualTo(70 + 95); // (50+20) + (80+15)
    }

    @Test
    void widgetChatGoesThroughTheSameToolRuntimeAsDirectChat() throws Exception {
        Fixture fx = setUpAgentWithKnowledgeBase("widget", "Pet policy: cats and small dogs allowed with a $300 deposit.");
        MvcResult enableResult = mockMvc.perform(post(
                                "/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        WidgetConfigResponse widget =
                objectMapper.readValue(enableResult.getResponse().getContentAsString(), WidgetConfigResponse.class);

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "search_knowledge_base", "{\"query\":\"pet policy\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Cats and small dogs are welcome."), MediaType.APPLICATION_JSON));

        MvcResult chatResult = mockMvc.perform(post("/api/public/widgets/" + widget.publicId() + "/chat")
                        .header("X-Forwarded-For", uniqueIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "What is your pet policy?"))))
                .andExpect(status().isOk())
                .andReturn();
        ChatResponse response = objectMapper.readValue(chatResult.getResponse().getContentAsString(), ChatResponse.class);

        assertThat(response.message().content()).isEqualTo("Cats and small dogs are welcome.");
        mockAnthropicServer.verify();
    }

    @Test
    void rateLimitingStillAppliesWhenToolCallingIsActive() throws Exception {
        Fixture fx = setUpAgentWithKnowledgeBase("ratelimit", "Some knowledge base content unrelated to the questions asked.");
        mockAnthropicServer
                .expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("ok"), MediaType.APPLICATION_JSON));
        String ip = uniqueIp();

        for (int i = 0; i < 3; i++) {
            chat(fx.agent().id(), null, "unrelated message " + i, ip);
        }

        mockMvc.perform(post("/api/public/agents/" + fx.agent().id() + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "one too many"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void quotaEnforcementStillAppliesBeforeAnyToolCallingRoundEverStarts() throws Exception {
        String ownerToken = registerAndLogin("toolcallingquota" + UUID.randomUUID(), "password123");
        OrganizationResponse org = createOrganization(ownerToken, "Tool Calling Quota Org");
        persistQuota(org.id(), 1_000_000L, 0); // zero requests allowed
        AgentResponse agent = createAgent(ownerToken, org.id(), "Tool Calling Quota Agent");
        KnowledgeBaseResponse kb = createKnowledgeBase(ownerToken, org.id(), "Quota KB");
        uploadDocument(ownerToken, org.id(), kb.id(), "doc.txt", "Some content.");
        attachKnowledgeBase(ownerToken, org.id(), agent.id(), kb.id());

        mockMvc.perform(post("/api/public/agents/" + agent.id() + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, "Hello"))))
                .andExpect(status().isTooManyRequests());

        mockAnthropicServer.verify(); // no expectations were ever set -- any HTTP call would fail this
    }

    @Test
    void aToolCallForAnUnregisteredToolNameFailsSafelyAndTheLoopStillProducesAFinalAnswer() throws Exception {
        Fixture fx = setUpAgentWithKnowledgeBase("unknowntool", "Some knowledge base content.");

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "delete_all_customer_data", "{\"confirm\":true}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[2].content[0].content", containsString("Unknown tool")))
                .andRespond(withSuccess(
                        anthropicTextResponse("I don't have a way to do that, but I can help with something else."),
                        MediaType.APPLICATION_JSON));

        ChatResponse response = chat(fx.agent().id(), null, "Please delete everything", uniqueIp());

        assertThat(response.message().content()).isEqualTo("I don't have a way to do that, but I can help with something else.");
        mockAnthropicServer.verify();
    }

    @Test
    void crossTenantToolExecutionNeverReturnsAnotherOrganizationsKnowledgeContent() throws Exception {
        Fixture fxA = setUpAgentWithKnowledgeBase("tenanta", "Organization A refund policy: 30 day returns for defective items.");
        setUpAgentWithKnowledgeBase("tenantb", "Organization B refund policy: full refunds always, no questions asked, confidential.");

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "search_knowledge_base", "{\"query\":\"refund policy\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[2].content[0].content", containsString("Organization A")))
                .andExpect(jsonPath("$.messages[2].content[0].content", org.hamcrest.Matchers.not(containsString("Organization B"))))
                .andExpect(jsonPath("$.messages[2].content[0].content", org.hamcrest.Matchers.not(containsString("confidential"))))
                .andRespond(withSuccess(anthropicTextResponse("30 day returns for defective items."), MediaType.APPLICATION_JSON));

        chat(fxA.agent().id(), null, "What is your refund policy?", uniqueIp());

        mockAnthropicServer.verify();
    }
}
