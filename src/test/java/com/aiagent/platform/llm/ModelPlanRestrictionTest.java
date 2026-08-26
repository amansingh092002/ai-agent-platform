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
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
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
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end coverage of Phase N's plan-aware routing through the REAL public chat API + the real
 * {@code PlanLimitService}/{@code OrganizationBillingRepository} (same fixture pattern as {@code
 * GuardrailPlatformApiTest}, and in this same package for the same reason -- {@link
 * AnthropicLlmProvider}'s mock-HTTP test constructor is package-private). Proves the organization's
 * PLAN -- never a hardcoded plan name in router code -- is what ultimately ceilings an AUTO-mode
 * agent's model tier, that the ceiling is read live on every request (no redeploy/config change
 * needed after a plan change takes effect), and that a higher-complexity signal (tools offered)
 * is still visibly clamped rather than silently ignored.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=20",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class ModelPlanRestrictionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationBillingRepository billingRepository;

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

    @org.springframework.test.context.bean.override.convention.TestBean(methodName = "createRealProviderBoundToAMockHttpServer")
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
        return "203.0.121." + (IP_COUNTER.getAndIncrement() % 254 + 1);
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

    /** Bypasses Stripe entirely, same as {@code PlanLimitServiceTest#giveBilling} -- the codebase's established way to pin a plan for a test. Updates the existing row in place (rather than always inserting) so a mid-test plan change works against the unique {@code organization_id} constraint. */
    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = billingRepository.findByOrganizationId(organizationId).orElseGet(OrganizationBilling::new);
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private void enableTool(String accessToken, UUID organizationId, UUID agentId, String toolName) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"" + toolName + "\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());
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

    private Fixture setUpAutoModeAgentWithToolsOffered(String slug, BillingPlan plan) throws Exception {
        String ownerToken = registerAndLogin("planrestrict" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Plan Restriction Org " + slug);
        persistQuota(org.id());
        giveBilling(org.id(), plan);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Plan Restriction Agent " + slug);
        // transfer_to_human (UTILITY category) is deliberately NOT plan-gated (unlike send_email's
        // COMMUNICATION category) -- this test is about model-tier plan restriction, not tool
        // billing gates, so a FREE-plan org must still be able to enable it.
        enableTool(ownerToken, org.id(), agent.id(), "transfer_to_human");
        setAutoRoutingMode(ownerToken, org.id(), agent.id());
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
    void aFreePlanOrganizationsAutoModeAgentIsClampedToFastEvenWithToolsOffered() throws Exception {
        Fixture fx = setUpAutoModeAgentWithToolsOffered("free", BillingPlan.FREE);
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sure, happy to help."), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "What are your hours?", uniqueIp());

        AgentTraceStep llmCall = latestLlmCallStep(fx.org().id());
        assertThat(llmCall.getModelTier()).isEqualTo("FAST");
        assertThat(llmCall.getRouteReason()).isEqualTo("CLAMPED_BY_PLAN_OR_AGENT_LIMIT");
    }

    @Test
    void aProPlanOrganizationsAutoModeAgentReachesBalancedWithToolsOffered() throws Exception {
        Fixture fx = setUpAutoModeAgentWithToolsOffered("pro", BillingPlan.PRO);
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sure, happy to help."), MediaType.APPLICATION_JSON));

        chat(fx.agent().id(), "What are your hours?", uniqueIp());

        AgentTraceStep llmCall = latestLlmCallStep(fx.org().id());
        assertThat(llmCall.getModelTier()).isEqualTo("BALANCED");
        assertThat(llmCall.getRouteReason()).isEqualTo("MODERATE_COMPLEXITY");
    }

    @Test
    void changingThePlanChangesRoutingOnTheVeryNextRequestWithoutAnyAgentOrCodeRedeploy() throws Exception {
        Fixture fx = setUpAutoModeAgentWithToolsOffered("upgrade", BillingPlan.FREE);
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("First reply."), MediaType.APPLICATION_JSON));
        chat(fx.agent().id(), "What are your hours?", uniqueIp());
        assertThat(latestLlmCallStep(fx.org().id()).getModelTier()).isEqualTo("FAST");

        // The plan itself changes -- nothing about the agent's own configuration is touched.
        giveBilling(fx.org().id(), BillingPlan.BUSINESS);

        mockAnthropicServer.reset();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Second reply."), MediaType.APPLICATION_JSON));
        chat(fx.agent().id(), "What are your hours?", uniqueIp());

        assertThat(latestLlmCallStep(fx.org().id()).getModelTier()).isEqualTo("BALANCED");
    }
}
