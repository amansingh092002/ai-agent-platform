package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.email.EmailSendResult;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.trace.AgentTrace;
import com.aiagent.platform.trace.AgentTraceExecutionType;
import com.aiagent.platform.trace.AgentTraceRepository;
import com.aiagent.platform.trace.AgentTraceStep;
import com.aiagent.platform.trace.AgentTraceStepRepository;
import com.aiagent.platform.trace.TraceStepType;
import com.aiagent.platform.trace.dto.AgentTraceDetailResponse;
import com.aiagent.platform.trace.dto.AgentTraceSummaryResponse;
import com.aiagent.platform.trace.dto.TraceReplayResponse;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end coverage of Phase L's trace platform through the REAL public chat + approval APIs
 * (same fixture pattern as {@code EmailApprovalTest}, and in this same package for the same
 * reason -- {@link AnthropicLlmProvider}'s mock-HTTP-server test constructor is package-private).
 * Covers: a plain completed chat produces a trace with REQUEST/MEMORY_RETRIEVAL/RAG_RETRIEVAL/
 * LLM_CALL/FINAL_RESPONSE steps and real token totals; a tool call produces a TOOL_CALL step; an
 * approval pause/resume links back to and finalizes the SAME trace; cross-tenant trace access is
 * indistinguishable from not-found; and replay re-executes in {@code dryRun=true} without ever
 * invoking the real email provider.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=20",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class TracePlatformApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AgentTraceRepository agentTraceRepository;

    @Autowired
    private AgentTraceStepRepository agentTraceStepRepository;

    @Autowired
    private LlmUsageRecordRepository llmUsageRecordRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private EmailProvider emailProvider;

    @TestBean(methodName = "createRealProviderBoundToAMockHttpServer")
    private AnthropicLlmProvider anthropicLlmProvider;

    private static MockRestServiceServer mockAnthropicServer;

    private static final AtomicInteger IP_COUNTER = new AtomicInteger(1);

    private final List<UUID> createdOrganizationIds = new ArrayList<>();
    private final List<String> createdUsernames = new ArrayList<>();

    @SuppressWarnings("unused")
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
            organizationRepository.findById(organizationId).ifPresent(organizationRepository::delete);
        }
        createdOrganizationIds.clear();
        createdUsernames.forEach(username -> userRepository.findByUsernameOrEmail(username).ifPresent(userRepository::delete));
        createdUsernames.clear();
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

    private String uniqueIp() {
        return "203.0.119." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private String anthropicTextResponse(String text) {
        return """
                {"id":"msg_final","type":"message","role":"assistant","model":"claude-sonnet-5",
                 "content":[{"type":"text","text":"%s"}],"stop_reason":"end_turn",
                 "usage":{"input_tokens":80,"output_tokens":15}}
                """.formatted(text);
    }

    private String anthropicToolUseResponse(String toolCallId, String toolName, String argumentsJson) {
        return """
                {"id":"msg_tool_use","type":"message","role":"assistant","model":"claude-sonnet-5",
                 "content":[{"type":"tool_use","id":"%s","name":"%s","input":%s}],"stop_reason":"tool_use",
                 "usage":{"input_tokens":50,"output_tokens":20}}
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
        CreateAgentRequest request =
                new CreateAgentRequest(name, "d", "You are a sales assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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

    private void enableTools(String accessToken, UUID organizationId, UUID agentId, String... toolNames) throws Exception {
        String tools = List.of(toolNames).stream()
                .map(name -> "{\"toolName\":\"" + name + "\",\"enabled\":true,\"configurationJson\":null}")
                .collect(java.util.stream.Collectors.joining(","));
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[" + tools + "]}"))
                .andExpect(status().isOk());
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("trace" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Trace Org " + slug);
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id(), "Trace Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private ChatResponse chat(UUID agentId, String message, String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/public/agents/" + agentId + "/chat")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(null, message))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);
    }

    private List<AgentTraceSummaryResponse> listTraces(String token, UUID organizationId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + organizationId + "/traces")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return List.of(objectMapper.readValue(result.getResponse().getContentAsString(), AgentTraceSummaryResponse[].class));
    }

    @Test
    void aCompletedChatProducesATraceWithTheFullTimelineAndRealTokenTotals() throws Exception {
        Fixture fx = setUpAgent("basic");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Hello there!"), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "Hi, are you open on weekends?", uniqueIp());

        List<AgentTraceSummaryResponse> traces = listTraces(fx.ownerToken(), fx.org().id());
        assertThat(traces).hasSize(1);
        AgentTraceSummaryResponse summary = traces.get(0);
        assertThat(summary.status()).isEqualTo("COMPLETED");
        assertThat(summary.channel()).isEqualTo("WEB");
        assertThat(summary.executionType()).isEqualTo("CHAT");
        assertThat(summary.totalTokens()).isEqualTo(95);

        MvcResult detailResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/traces/" + summary.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        AgentTraceDetailResponse detail =
                objectMapper.readValue(detailResult.getResponse().getContentAsString(), AgentTraceDetailResponse.class);
        List<String> stepTypes = detail.steps().stream().map(step -> step.stepType()).toList();
        assertThat(stepTypes).containsExactly("REQUEST", "MEMORY_RETRIEVAL", "RAG_RETRIEVAL", "LLM_CALL", "FINAL_RESPONSE");
        assertThat(detail.steps().get(3).provider()).isEqualTo("ANTHROPIC");
        assertThat(detail.steps().get(3).inputTokens()).isEqualTo(80);
        assertThat(detail.steps().get(3).outputTokens()).isEqualTo(15);
    }

    @Test
    void aToolCallProducesAToolCallStepCapturingTheCallAndItsResultTogether() throws Exception {
        Fixture fx = setUpAgent("tool");
        enableTools(fx.ownerToken(), fx.org().id(), fx.agent().id(), "add_crm_note");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_1", "add_crm_note", "{\"note\":\"Interested in 3BHK\"}"), MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Noted!"), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "Please note I want a 3BHK", uniqueIp());

        List<AgentTraceSummaryResponse> traces = listTraces(fx.ownerToken(), fx.org().id());
        MvcResult detailResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/traces/" + traces.get(0).id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        AgentTraceDetailResponse detail =
                objectMapper.readValue(detailResult.getResponse().getContentAsString(), AgentTraceDetailResponse.class);
        assertThat(detail.steps()).anySatisfy(step -> {
            assertThat(step.stepType()).isEqualTo("TOOL_CALL");
            assertThat(step.name()).isEqualTo("add_crm_note");
            // No lead was captured for this conversation, so the tool fails safely -- still ONE
            // TOOL_CALL step carrying both the attempted call and its (failure) result, never a
            // separate TOOL_RESULT step.
            assertThat(step.success()).isFalse();
        });
    }

    @Test
    void anApprovalPauseAndResumeLinksBackToAndFinalizesTheSameTrace() throws Exception {
        Fixture fx = setUpAgent("approval");
        enableTools(fx.ownerToken(), fx.org().id(), fx.agent().id(), "send_email");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_email", "send_email",
                                "{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}"),
                        MediaType.APPLICATION_JSON));
        // Both expectations are registered up front, before any request is dispatched --
        // MockRestServiceServer's default expectation manager rejects adding a new expectation
        // once any prior one has already been satisfied (see EmailApprovalTest's identical
        // pattern for the same reason).
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("The brochure is on its way!"), MediaType.APPLICATION_JSON));
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.ok());

        ChatResponse chatResponse = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        assertThat(chatResponse.state()).isEqualTo(ChatState.APPROVAL_REQUIRED);

        List<AgentTraceSummaryResponse> pausedTraces = listTraces(fx.ownerToken(), fx.org().id());
        assertThat(pausedTraces).hasSize(1);
        assertThat(pausedTraces.get(0).status()).isEqualTo("APPROVAL_PAUSED");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk());

        List<AgentTraceSummaryResponse> resolvedTraces = listTraces(fx.ownerToken(), fx.org().id());
        assertThat(resolvedTraces).hasSize(1);
        assertThat(resolvedTraces.get(0).id()).isEqualTo(pausedTraces.get(0).id());
        assertThat(resolvedTraces.get(0).status()).isEqualTo("COMPLETED");
    }

    @Test
    void crossTenantTraceAccessIsIndistinguishableFromNotFound() throws Exception {
        Fixture fx = setUpAgent("tenantA");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Hi!"), MediaType.APPLICATION_JSON));
        chat(fx.agent().id(), "Hello", uniqueIp());
        UUID traceId = listTraces(fx.ownerToken(), fx.org().id()).get(0).id();

        Fixture other = setUpAgent("tenantB");

        mockMvc.perform(get("/api/organizations/" + other.org().id() + "/traces/" + traceId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + other.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void replayingATraceReExecutesInDryRunAndNeverCallsTheRealEmailProvider() throws Exception {
        Fixture fx = setUpAgent("replay");
        enableTools(fx.ownerToken(), fx.org().id(), fx.agent().id(), "send_email");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools/send_email")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policy\":\"AUTO_EXECUTE\"}"))
                .andExpect(status().isOk());
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_email", "send_email",
                                "{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sent!"), MediaType.APPLICATION_JSON));
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.ok());

        chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        verify(emailProvider).sendEmail(any());
        UUID originalTraceId = listTraces(fx.ownerToken(), fx.org().id()).get(0).id();

        mockAnthropicServer.reset();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_email_2", "send_email",
                                "{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sent again!"), MediaType.APPLICATION_JSON));

        MvcResult replayResult = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/traces/" + originalTraceId + "/replay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        TraceReplayResponse replay = objectMapper.readValue(replayResult.getResponse().getContentAsString(), TraceReplayResponse.class);

        assertThat(replay.newTraceId()).isNotEqualTo(originalTraceId);
        // Still exactly ONE real send -- the replay's send_email call was simulated (dryRun=true).
        verify(emailProvider).sendEmail(any());

        AgentTrace replayTrace = agentTraceRepository.findByIdAndOrganizationId(replay.newTraceId(), fx.org().id()).orElseThrow();
        assertThat(replayTrace.getExecutionType()).isEqualTo(AgentTraceExecutionType.EVALUATION);
        List<AgentTraceStep> replaySteps = agentTraceStepRepository.findByTraceIdOrderBySequenceNumberAsc(replayTrace.getId());
        assertThat(replaySteps).anySatisfy(step -> {
            assertThat(step.getStepType()).isEqualTo(TraceStepType.TOOL_CALL);
            assertThat(step.getOutputSummary()).contains("\"simulated\":true");
        });
    }
}
