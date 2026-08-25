package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.memory.AgentMemoryRepository;
import com.aiagent.platform.memory.MemorySubjectType;
import com.aiagent.platform.memory.MemoryType;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full-chain memory coverage: {@code ChatController} -&gt; {@code ChatService} -&gt; {@code
 * ConversationContextBuilder} -&gt; {@code AgentRuntime} -&gt; {@link LlmUsageGuard} -&gt; the
 * REAL {@link AnthropicLlmProvider} -&gt; a mocked Anthropic HTTP server -&gt; the REAL {@code
 * SaveMemoryTool}/{@code ForgetMemoryTool} -&gt; real Postgres -&gt; back through the same real
 * provider for a later turn, proving the saved fact is actually injected as its own "MEMORY
 * CONTEXT" system-prompt section, and that forgetting it removes that section entirely. Mirrors
 * {@code ToolCallingChatIntegrationTest} exactly (same package for {@code @TestBean} access, same
 * "not @Transactional because ToolExecutor runs on its own virtual thread" reasoning -- see this
 * class's own tearDown). The real Anthropic API is never called.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=10",
        "app.rate-limit.public-chat.window-seconds=60",
})
@AutoConfigureMockMvc
class MemoryToolCallingIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository llmUsageRecordRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private AgentMemoryRepository agentMemoryRepository;

    @Autowired
    private UserRepository userRepository;

    @TestBean(methodName = "createRealProviderBoundToAMockHttpServer")
    private AnthropicLlmProvider anthropicLlmProvider;

    private static MockRestServiceServer mockAnthropicServer;
    private static final AtomicInteger IP_COUNTER = new AtomicInteger(1);

    private final List<UUID> createdOrganizationIds = new ArrayList<>();
    private final List<String> createdUsernames = new ArrayList<>();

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

    @AfterEach
    void tearDown() {
        for (UUID organizationId : createdOrganizationIds) {
            llmUsageRecordRepository.findByOrganizationId(organizationId).forEach(llmUsageRecordRepository::delete);
            agentMemoryRepository.findAll().stream()
                    .filter(m -> organizationId.equals(m.getOrganizationId()))
                    .forEach(agentMemoryRepository::delete);
            organizationRepository.findById(organizationId).ifPresent(organizationRepository::delete);
        }
        createdOrganizationIds.clear();
        createdUsernames.forEach(username -> userRepository.findByUsernameOrEmail(username).ifPresent(userRepository::delete));
        createdUsernames.clear();
    }

    private String uniqueIp() {
        return "203.0.118." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private String anthropicTextResponse(String text) {
        return """
                {"id": "msg_final", "type": "message", "role": "assistant", "model": "claude-sonnet-5",
                 "content": [{"type": "text", "text": "%s"}], "stop_reason": "end_turn",
                 "usage": {"input_tokens": 80, "output_tokens": 15}}
                """.formatted(text);
    }

    private String anthropicToolUseResponse(String toolCallId, String toolName, String argumentsJson) {
        return """
                {"id": "msg_tool_use", "type": "message", "role": "assistant", "model": "claude-sonnet-5",
                 "content": [{"type": "tool_use", "id": "%s", "name": "%s", "input": %s}], "stop_reason": "tool_use",
                 "usage": {"input_tokens": 50, "output_tokens": 20}}
                """.formatted(toolCallId, toolName, argumentsJson);
    }

    private String registerAndLogin(String username) throws Exception {
        createdUsernames.add(username);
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

    private OrganizationResponse createOrganization(String accessToken, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationResponse organization = objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
        createdOrganizationIds.add(organization.id());
        return organization;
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

    private void persistQuota(UUID organizationId) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(1_000_000L);
        quota.setMonthlyRequestLimit(1000);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);
    }

    private void enableTool(String accessToken, UUID organizationId, UUID agentId, String toolName) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"" + toolName + "\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());
    }

    private void enableTools(String accessToken, UUID organizationId, UUID agentId, String... toolNames) throws Exception {
        StringBuilder json = new StringBuilder("{\"tools\":[");
        for (int i = 0; i < toolNames.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"toolName\":\"").append(toolNames[i]).append("\",\"enabled\":true,\"configurationJson\":null}");
        }
        json.append("]}");
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.toString()))
                .andExpect(status().isOk());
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
    void savingRecallingAndForgettingAFactWorksEndToEndThroughRealToolExecution() throws Exception {
        String ownerToken = registerAndLogin("memoryint" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Memory Integration Org");
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id(), "Memory Integration Agent");
        enableTools(ownerToken, org.id(), agent.id(), "save_memory", "forget_memory");
        String ip = uniqueIp();

        // Register every expected HTTP exchange BEFORE the first real request -- MockRestServiceServer
        // refuses to add expectations after any real request has already been dispatched.
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.tools[?(@.name=='save_memory')]").exists())
                .andRespond(withSuccess(
                        anthropicToolUseResponse("call-save-1", "save_memory",
                                "{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\",\"value\":\"80 lakh\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Got it, I'll remember that."), MediaType.APPLICATION_JSON));
        // Turn 2: a plain question -- the request's own system prompt must now carry MEMORY CONTEXT.
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.system", containsString("MEMORY CONTEXT")))
                .andExpect(jsonPath("$.system", containsString("80 lakh")))
                .andExpect(jsonPath("$.system", containsString("SYSTEM INSTRUCTIONS")))
                .andRespond(withSuccess(anthropicTextResponse("Sure, here is some help."), MediaType.APPLICATION_JSON));
        // Turn 3: forget it.
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.tools[?(@.name=='forget_memory')]").exists())
                .andRespond(withSuccess(
                        anthropicToolUseResponse("call-forget-1", "forget_memory", "{\"memoryType\":\"PREFERENCE\",\"key\":\"budget\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Okay, I've forgotten that."), MediaType.APPLICATION_JSON));
        // Turn 4: MEMORY CONTEXT must no longer be present at all.
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.system", not(containsString("MEMORY CONTEXT"))))
                .andRespond(withSuccess(anthropicTextResponse("Sure, anything else?"), MediaType.APPLICATION_JSON));

        ChatResponse turn1 = chat(agent.id(), null, "Remember that my budget is 80 lakh.", ip);
        UUID conversationId = turn1.conversationId();
        assertThat(turn1.message().content()).isEqualTo("Got it, I'll remember that.");

        String visitorId = conversationRepository.findById(conversationId).orElseThrow().getVisitorId();
        assertThat(agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
                agent.id(), MemorySubjectType.WEB_VISITOR, visitorId, MemoryType.PREFERENCE, "budget"))
                .isPresent()
                .get()
                .satisfies(memory -> assertThat(memory.getValue()).isEqualTo("80 lakh"));

        ChatResponse turn2 = chat(agent.id(), conversationId, "Can you help me find something?", ip);
        assertThat(turn2.message().content()).isEqualTo("Sure, here is some help.");

        ChatResponse turn3 = chat(agent.id(), conversationId, "Please forget my budget.", ip);
        assertThat(turn3.message().content()).isEqualTo("Okay, I've forgotten that.");
        assertThat(agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
                agent.id(), MemorySubjectType.WEB_VISITOR, visitorId, MemoryType.PREFERENCE, "budget"))
                .isEmpty();

        ChatResponse turn4 = chat(agent.id(), conversationId, "One more question.", ip);
        assertThat(turn4.message().content()).isEqualTo("Sure, anything else?");

        mockAnthropicServer.verify();
    }
}
