package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.appointment.Appointment;
import com.aiagent.platform.appointment.AppointmentRepository;
import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.approval.dto.ApprovalActionResponse;
import com.aiagent.platform.approval.dto.ApprovalDetailResponse;
import com.aiagent.platform.approval.dto.ApprovalSummaryResponse;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.widget.dto.WidgetConfigResponse;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full-chain Human-in-the-Loop coverage: chat -&gt; {@code AgentRuntime} pauses on {@code
 * book_appointment} (HIGH_RISK, default policy REQUIRE_APPROVAL) -&gt; a real, persisted {@code
 * ApprovalRequest} -&gt; the approvals dashboard API -&gt; approve/reject -&gt; real {@code
 * ToolExecutor} execution -&gt; {@code AgentRuntime} resume -&gt; a real second Anthropic call
 * (mocked HTTP) -&gt; final answer. Lives in this package for {@code @TestBean} access to {@code
 * AnthropicLlmProvider}'s package-private test constructor, mirroring {@code
 * ToolCallingChatIntegrationTest}, which this extends into Phase E territory.
 *
 * <p>Deliberately NOT {@code @Transactional} -- same reason as {@code
 * ToolCallingChatIntegrationTest}: {@code ToolExecutor} runs on its own virtual thread. Every
 * organization created here is a real, committed row, cleaned up manually in {@link #tearDown()}.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=3",
        "app.rate-limit.public-chat.window-seconds=60",
        // This class registers a new user per test (many tests register 2-3) -- comfortably
        // above the production-safe default (see application.yaml) so the suite never trips its
        // own rate limiter, matching ToolCallingChatIntegrationTest's equivalent concern.
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.approval.expiration-minutes=30",
})
@AutoConfigureMockMvc
class ApprovalApiTest {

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
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private ApprovalRequestRepository approvalRequestRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
            organizationRepository.findById(organizationId).ifPresent(organizationRepository::delete);
        }
        createdOrganizationIds.clear();
        createdUsernames.forEach(username -> userRepository.findByUsernameOrEmail(username).ifPresent(userRepository::delete));
        createdUsernames.clear();
        // This class registers many real users per run (raised well above the production-safe
        // default via app.rate-limit.register/login.max-requests above) -- but rate_limit_counters
        // is a table SHARED across every test class in the same `mvn test` run, keyed only by IP,
        // regardless of which Spring context incremented it. Without this, a later test class
        // still running under the production-safe DEFAULT limit would see an already-exhausted
        // counter and fail with 429s that have nothing to do with its own behavior.
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

    private String uniqueIp() {
        return "203.0.117." + (IP_COUNTER.getAndIncrement() % 254 + 1);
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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username);
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
    }

    private void removeMember(String ownerToken, UUID organizationId, String username) throws Exception {
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        MvcResult result = mockMvc.perform(get("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        var members = objectMapper.readTree(result.getResponse().getContentAsString());
        UUID membershipId = null;
        for (var member : members) {
            if (member.get("userId").asLong() == numericId) {
                membershipId = UUID.fromString(member.get("id").asString());
            }
        }
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/organizations/" + organizationId + "/members/" + membershipId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isNoContent());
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
                new CreateAgentRequest(name, "d", "You are a scheduling assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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

    /** PUT is full-replacement (see AgentToolService) -- pass every tool that should end up enabled in ONE call, never call this more than once per agent, or earlier tools silently get disabled. */
    private void enableTools(String accessToken, UUID organizationId, UUID agentId, String... toolNames) throws Exception {
        String tools = List.of(toolNames).stream()
                .map(name -> "{\"toolName\":\"" + name + "\",\"enabled\":true,\"configurationJson\":null}")
                .collect(Collectors.joining(","));
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[" + tools + "]}"))
                .andExpect(status().isOk());
    }

    private void patchTool(String accessToken, UUID organizationId, UUID agentId, String toolName, String body) throws Exception {
        mockMvc.perform(patch("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools/" + toolName)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    /** A future, in-business-hours (default config: UTC 9-17, Mon-Fri) weekday instant, so book_appointment's own validation never rejects it. */
    private String futureBusinessHoursStartTime() {
        ZonedDateTime date = ZonedDateTime.now(ZoneId.of("UTC")).plusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (date.getDayOfWeek().getValue() > 5) {
            date = date.plusDays(1);
        }
        return date.toInstant().toString();
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgentWithBookAppointment(String slug) throws Exception {
        String ownerToken = registerAndLogin("approval" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Approval Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Approval Agent " + slug);
        enableTools(ownerToken, org.id(), agent.id(), "book_appointment");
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

    private void mockBookAppointmentToolUse(String startTime) {
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "book_appointment",
                                "{\"customerName\":\"Jane Doe\",\"startTime\":\"" + startTime + "\"}"),
                        MediaType.APPLICATION_JSON));
    }

    private ApprovalActionResponse approve(String token, UUID organizationId, UUID approvalId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/approvals/" + approvalId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ApprovalActionResponse.class);
    }

    // ---- creation + chat state ----

    @Test
    void aHighRiskToolCallReturnsASafeApprovalRequiredStateWithNoSensitiveDetails() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("basic");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());

        ChatResponse response = chat(fx.agent().id(), "Book me for tomorrow at 10am", uniqueIp());

        assertThat(response.state()).isEqualTo(ChatState.APPROVAL_REQUIRED);
        assertThat(response.approvalId()).isNotNull();
        assertThat(response.message()).isNull();
        assertThat(response.safeMessage()).isNotNull();
        assertThat(response.safeMessage().toLowerCase()).doesNotContain("book_appointment").doesNotContain("tool");
        mockAnthropicServer.verify(); // only ONE call happened -- the loop genuinely paused, no second round-trip yet
    }

    @Test
    void widgetChatAlsoReturnsTheSameSafeApprovalRequiredState() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("widget");
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget/enable")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk());
        MvcResult widgetResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/widget")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        UUID publicId = objectMapper.readValue(widgetResult.getResponse().getContentAsString(), WidgetConfigResponse.class).publicId();
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());

        MvcResult result = mockMvc.perform(post("/api/public/widgets/" + publicId + "/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conversationId\":null,\"message\":\"Book me for tomorrow at 10am\",\"visitorId\":\"v1\"}"))
                .andExpect(status().isOk())
                .andReturn();
        ChatResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), ChatResponse.class);

        assertThat(response.state()).isEqualTo(ChatState.APPROVAL_REQUIRED);
        assertThat(response.approvalId()).isNotNull();
    }

    @Test
    void aPendingApprovalIsPersistedWithTheCorrectTenantLinkageAndSafeArgumentsSummary() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("persist");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fx.agent().id(), "Book me for tomorrow at 10am", uniqueIp());

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getOrganizationId()).isEqualTo(fx.org().id());
        assertThat(approval.getAgentId()).isEqualTo(fx.agent().id());
        assertThat(approval.getToolName()).isEqualTo("book_appointment");
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.PENDING);

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        ApprovalDetailResponse detail = objectMapper.readValue(result.getResponse().getContentAsString(), ApprovalDetailResponse.class);
        assertThat(detail.riskLevel()).isEqualTo("HIGH_RISK");
        assertThat(detail.argumentsSummary()).contains("Jane Doe");
    }

    // ---- approve / reject happy paths ----

    @Test
    void approvingExecutesTheToolExactlyOnceAndResumesToACompletedFinalAnswer() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("approve");
        // Both rounds' expectations must be registered BEFORE the first real request fires --
        // MockRestServiceServer refuses further expect(...) calls once actual requests have
        // started, even across separate MockMvc calls (chat() then, later, approve()).
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[2].content[0].content", org.hamcrest.Matchers.containsString("appointmentId")))
                .andRespond(withSuccess(anthropicTextResponse("You're all set for tomorrow at 10am."), MediaType.APPLICATION_JSON));

        ChatResponse chatResponse = chat(fx.agent().id(), "Book me for tomorrow at 10am", uniqueIp());
        ApprovalActionResponse action = approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        assertThat(action.state()).isEqualTo(ChatState.COMPLETED);
        assertThat(action.message().content()).isEqualTo("You're all set for tomorrow at 10am.");
        mockAnthropicServer.verify();

        List<Appointment> appointments =
                appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList();
        assertThat(appointments).hasSize(1);
        assertThat(appointments.get(0).getCustomerName()).isEqualTo("Jane Doe");

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.EXECUTED);
        assertThat(approval.getReviewedBy()).isNotNull();
    }

    @Test
    void rejectingNeverExecutesTheToolButStillResumesWithADecline() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("reject");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[2].content[0].content", org.hamcrest.Matchers.containsString("not approved")))
                .andRespond(withSuccess(anthropicTextResponse("I'm sorry, I wasn't able to book that."), MediaType.APPLICATION_JSON));

        ChatResponse chatResponse = chat(fx.agent().id(), "Book me for tomorrow at 10am", uniqueIp());
        MvcResult result = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"double-booked elsewhere\"}"))
                .andExpect(status().isOk())
                .andReturn();
        ApprovalActionResponse action = objectMapper.readValue(result.getResponse().getContentAsString(), ApprovalActionResponse.class);

        assertThat(action.state()).isEqualTo(ChatState.COMPLETED);
        assertThat(action.message().content()).isEqualTo("I'm sorry, I wasn't able to book that.");
        List<Appointment> appointments =
                appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList();
        assertThat(appointments).isEmpty();

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.REJECTED);
        assertThat(approval.getRejectionReason()).isEqualTo("double-booked elsewhere");
    }

    // ---- RAG + approval regression ----

    @Test
    void anAutoExecuteToolInTheSameAgentStillWorksNormallyAlongsideAnApprovalRequiredOne() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("mixed");
        enableTools(fx.ownerToken(), fx.org().id(), fx.agent().id(), "book_appointment", "search_knowledge_base");
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.tools[*].name").isArray())
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_search", "search_knowledge_base", "{\"query\":\"hours\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_book", "book_appointment",
                                "{\"customerName\":\"Jane Doe\",\"startTime\":\"" + futureBusinessHoursStartTime() + "\"}"),
                        MediaType.APPLICATION_JSON));

        ChatResponse response = chat(fx.agent().id(), "What are your hours, and can you book me tomorrow at 10am?", uniqueIp());

        assertThat(response.state()).isEqualTo(ChatState.APPROVAL_REQUIRED);
        mockAnthropicServer.verify(); // proves the auto-execute search ran AND a second real LLM round-trip happened before pausing
    }

    // ---- RBAC / tenant isolation ----

    @Test
    void nonMemberCannotViewOrApprove() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("nonmember");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());
        String outsiderToken = registerAndLogin("outsider" + UUID.randomUUID());

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());

        assertThat(approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow().getStatus()).isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    void viewerCanListAndViewButCannotApprove() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("viewer");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());
        String viewerToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "approvalviewer" + UUID.randomUUID(), "VIEWER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/approvals")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void anotherOrganizationCanNeverAccessOrApproveThisApproval() throws Exception {
        Fixture fxA = setUpAgentWithBookAppointment("tenanta");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fxA.agent().id(), "book it", uniqueIp());
        Fixture fxB = setUpAgentWithBookAppointment("tenantb");

        mockMvc.perform(get("/api/organizations/" + fxB.org().id() + "/approvals/" + chatResponse.approvalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxB.ownerToken()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/organizations/" + fxB.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fxB.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void revokedMembershipInvalidatesTheFormerMembersAbilityToApprove() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("revoked");
        String memberUsername = "revokedmember" + UUID.randomUUID();
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), memberUsername, "MEMBER");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        removeMember(fx.ownerToken(), fx.org().id(), memberUsername);

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isNotFound());
        assertThat(approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow().getStatus()).isEqualTo(ApprovalStatus.PENDING);
    }

    // ---- replay / expiry / revalidation ----

    @Test
    void approvingAnAlreadyApprovedRequestIsRejectedAsAConflict() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("replay");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Booked."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());
        approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isConflict());

        List<Appointment> appointments =
                appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList();
        assertThat(appointments).hasSize(1); // still exactly one -- the replay never executed a second time
    }

    @Test
    void rejectingAnAlreadyRejectedRequestIsRejectedAsAConflict() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("rereject");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Ok."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isConflict());
    }

    @Test
    void anExpiredApprovalCannotBeApprovedAndIsMarkedExpired() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("expired");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        approval.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        approvalRequestRepository.save(approval);

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isConflict());

        assertThat(approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow().getStatus()).isEqualTo(ApprovalStatus.EXPIRED);
        assertThat(appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList()).isEmpty();
    }

    @Test
    void aDisabledToolCannotExecuteAfterApprovalEvenThoughTheApprovalItselfSucceeds() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("disabled");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(jsonPath("$.messages[2].content[0].content", org.hamcrest.Matchers.containsString("no longer enabled")))
                .andRespond(withSuccess(anthropicTextResponse("That's no longer available, sorry."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[]}"))
                .andExpect(status().isOk());

        ApprovalActionResponse action = approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        assertThat(action.state()).isEqualTo(ChatState.COMPLETED); // the CONVERSATION still resumes cleanly...
        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.FAILED); // ...but the approval itself is FAILED, never EXECUTED
        assertThat(appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList()).isEmpty();
    }

    @Test
    void policyChangedToDenyAfterApprovalCreationIsRecheckedAndFailsSafely() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("policychanged");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sorry, that's not possible."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        patchTool(fx.ownerToken(), fx.org().id(), fx.agent().id(), "book_appointment", "{\"policy\":\"DENY\"}");

        approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.FAILED);
        assertThat(appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList()).isEmpty();
    }

    @Test
    void malformedlyStoredArgumentsFailSafelyWithoutExecutingOrThrowing() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("malformed");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Something went wrong, sorry."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        approval.setRequestedArgumentsJson("{ not valid json");
        approvalRequestRepository.save(approval);

        approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        ApprovalRequest reloaded = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ApprovalStatus.FAILED);
        assertThat(appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList()).isEmpty();
    }

    @Test
    void sensitiveLookingArgumentFieldNamesAreRedactedBeforeEverBeingStored() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("redact");
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_01", "book_appointment",
                                "{\"customerName\":\"Jane Doe\",\"startTime\":\"" + futureBusinessHoursStartTime()
                                        + "\",\"apiKey\":\"sk-should-never-be-stored\"}"),
                        MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        ApprovalDetailResponse detail = objectMapper.readValue(result.getResponse().getContentAsString(), ApprovalDetailResponse.class);

        assertThat(detail.requestedArgumentsJson()).doesNotContain("sk-should-never-be-stored").contains("[REDACTED]");
    }

    // ---- double-approval concurrency ----

    @Test
    void onlyOneOfTwoConcurrentApproveRequestsSucceeds() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("concurrency");
        mockBookAppointmentToolUse(futureBusinessHoursStartTime());
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Booked."), MediaType.APPLICATION_JSON));
        ChatResponse chatResponse = chat(fx.agent().id(), "book it", uniqueIp());

        int attempts = 5;
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        CountDownLatch startLatch = new CountDownLatch(1);
        try {
            List<Callable<Integer>> tasks = IntStream.range(0, attempts)
                    .<Callable<Integer>>mapToObj(i -> () -> {
                        startLatch.await();
                        MvcResult result = mockMvc.perform(
                                        post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                                .andReturn();
                        return result.getResponse().getStatus();
                    })
                    .collect(Collectors.toList());
            List<Future<Integer>> futures = tasks.stream().map(executor::submit).collect(Collectors.toList());
            startLatch.countDown();

            long successes = 0;
            for (Future<Integer> future : futures) {
                if (future.get(30, TimeUnit.SECONDS) == 200) {
                    successes++;
                }
            }

            assertThat(successes).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }

        List<Appointment> appointments =
                appointmentRepository.findAll().stream().filter(a -> a.getOrganizationId().equals(fx.org().id())).toList();
        assertThat(appointments).hasSize(1); // exactly one execution, regardless of how many requests raced
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        Fixture fx = setUpAgentWithBookAppointment("unauth");
        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/approvals")).andExpect(status().isUnauthorized());
    }
}
