package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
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
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.router.dto.UpdateModelRoutingConfigRequest;
import com.aiagent.platform.trace.AgentTrace;
import com.aiagent.platform.trace.AgentTraceRepository;
import com.aiagent.platform.trace.AgentTraceStep;
import com.aiagent.platform.trace.AgentTraceStepRepository;
import com.aiagent.platform.trace.TraceStepType;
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
import org.springframework.data.domain.PageRequest;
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
 * End-to-end proof that a real chat turn's {@code AgentTrace}/{@code AgentTraceStep} LLM_CALL row
 * is enriched with {@code modelTier}/{@code routeReason} through the REAL public chat API -- the
 * phase's own "enrich existing LLM_CALL metadata, do NOT create a new trace hierarchy" requirement
 * (see {@code AgentTraceStep}'s two new nullable columns). Lives in {@code com.aiagent.platform.llm}
 * for the same reason {@code TracePlatformApiTest}/{@code GuardrailPlatformApiTest} do -- {@link
 * AnthropicLlmProvider}'s mock-HTTP test constructor is package-private.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=20",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class ModelTraceTest {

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
    private LlmUsageRecordRepository llmUsageRecordRepository;

    @Autowired
    private AgentTraceRepository agentTraceRepository;

    @Autowired
    private AgentTraceStepRepository agentTraceStepRepository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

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
        return "203.0.122." + (IP_COUNTER.getAndIncrement() % 254 + 1);
    }

    private String anthropicTextResponse(String text) {
        return """
                {"id":"msg_final","type":"message","role":"assistant","model":"claude-sonnet-5",
                 "content":[{"type":"text","text":"%s"}],"stop_reason":"end_turn",
                 "usage":{"input_tokens":80,"output_tokens":15}}
                """.formatted(text);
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

    private void setAutoRoutingMode(String accessToken, UUID organizationId, UUID agentId) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/model-routing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateModelRoutingConfigRequest("AUTO", null, null))))
                .andExpect(status().isOk());
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("modeltrace" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Model Trace Org " + slug);
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id(), "Model Trace Agent " + slug);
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

    private AgentTraceStep latestLlmCallStep(UUID organizationId) {
        List<AgentTrace> traces = agentTraceRepository.findByOrganizationIdOrderByStartedAtDesc(organizationId, PageRequest.of(0, 1));
        List<AgentTraceStep> steps = agentTraceStepRepository.findByTraceIdOrderBySequenceNumberAsc(traces.get(0).getId());
        return steps.stream().filter(s -> s.getStepType() == TraceStepType.LLM_CALL).findFirst().orElseThrow();
    }

    @Test
    void aFixedModeAgentsLlmCallStepIsEnrichedWithItsCatalogTierAndTheFixedModeReasonCode() throws Exception {
        Fixture fx = setUpAgent("fixed");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Hello there."), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "Hi", uniqueIp());

        AgentTraceStep llmCall = latestLlmCallStep(fx.org().id());
        // claude-sonnet-5 is configured as BALANCED tier in the application.yaml catalog.
        assertThat(llmCall.getModelTier()).isEqualTo("BALANCED");
        assertThat(llmCall.getRouteReason()).isEqualTo("FIXED_MODE");
        assertThat(llmCall.getStepType()).isEqualTo(TraceStepType.LLM_CALL);
    }

    @Test
    void anAutoModeAgentsShortFirstRoundIsRecordedAsLowComplexityAtTheFastTier() throws Exception {
        Fixture fx = setUpAgent("auto");
        setAutoRoutingMode(fx.ownerToken(), fx.org().id(), fx.agent().id());
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Hi!"), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "Hi", uniqueIp());

        AgentTraceStep llmCall = latestLlmCallStep(fx.org().id());
        assertThat(llmCall.getModelTier()).isEqualTo("FAST");
        assertThat(llmCall.getRouteReason()).isEqualTo("LOW_COMPLEXITY");
    }
}
