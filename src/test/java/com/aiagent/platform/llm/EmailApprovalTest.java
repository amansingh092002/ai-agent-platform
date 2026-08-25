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
import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.approval.dto.ApprovalActionResponse;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.email.EmailMessage;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.email.EmailSendResult;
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
 * {@code send_email} (HIGH_RISK, default policy REQUIRE_APPROVAL, see {@code SendEmailTool}'s
 * Javadoc) through the exact same Human-in-the-Loop machinery as {@code book_appointment} --
 * mirrors {@code ApprovalApiTest}, reusing it without any duplicated approval logic (see the
 * phase's own explicit "do not duplicate approval logic" requirement). {@link EmailProvider} is
 * mocked so no automated test ever sends a real email.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=3",
        "app.rate-limit.public-chat.window-seconds=60",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.approval.expiration-minutes=30",
})
@AutoConfigureMockMvc
class EmailApprovalTest {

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
    private ApprovalRequestRepository approvalRequestRepository;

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
        return "203.0.118." + (IP_COUNTER.getAndIncrement() % 254 + 1);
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

    private void persistQuota(UUID organizationId, long monthlyTokenLimit, int monthlyRequestLimit) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(monthlyTokenLimit);
        quota.setMonthlyRequestLimit(monthlyRequestLimit);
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

    private Fixture setUpAgentWithSendEmail(String slug) throws Exception {
        String ownerToken = registerAndLogin("emailapproval" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Email Approval Org " + slug);
        persistQuota(org.id(), 1_000_000L, 1000);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Email Approval Agent " + slug);
        enableTools(ownerToken, org.id(), agent.id(), "send_email");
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

    private void mockSendEmailToolUse() {
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_email", "send_email",
                                "{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}"),
                        MediaType.APPLICATION_JSON));
    }

    private ApprovalActionResponse approve(String token, UUID organizationId, UUID approvalId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/approvals/" + approvalId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), ApprovalActionResponse.class);
    }

    @Test
    void sendEmailIsHighRiskAndPausesForApprovalByDefault() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("basic");
        mockSendEmailToolUse();

        ChatResponse response = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());

        assertThat(response.state()).isEqualTo(ChatState.APPROVAL_REQUIRED);
        assertThat(response.approvalId()).isNotNull();
        verify(emailProvider, never()).sendEmail(any());

        ApprovalRequest approval = approvalRequestRepository.findById(response.approvalId()).orElseThrow();
        assertThat(approval.getToolName()).isEqualTo("send_email");
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    void approvingActuallySendsTheEmailExactlyOnceAndResumesToACompletedFinalAnswer() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("approve");
        mockSendEmailToolUse();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("The brochure is on its way!"), MediaType.APPLICATION_JSON));
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.ok());

        ChatResponse chatResponse = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        ApprovalActionResponse action = approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        assertThat(action.state()).isEqualTo(ChatState.COMPLETED);
        verify(emailProvider).sendEmail(new EmailMessage("jane@example.com", "Brochure", "Here it is."));
        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.EXECUTED);
    }

    @Test
    void rejectingNeverSendsTheEmailButStillResumesWithADecline() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("reject");
        mockSendEmailToolUse();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Okay, I won't send that."), MediaType.APPLICATION_JSON));

        ChatResponse chatResponse = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"not ready yet\"}"))
                .andExpect(status().isOk());

        verify(emailProvider, never()).sendEmail(any());
        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.REJECTED);
    }

    @Test
    void anOrganizationCanOverrideSendEmailToAutoExecute() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("autoexecute");
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/organizations/" + fx.org().id() + "/agents/" + fx.agent().id() + "/tools/send_email")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policy\":\"AUTO_EXECUTE\"}"))
                .andExpect(status().isOk());
        mockSendEmailToolUse();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sent!"), MediaType.APPLICATION_JSON));
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.ok());

        ChatResponse response = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());

        assertThat(response.state()).isEqualTo(ChatState.COMPLETED);
        verify(emailProvider).sendEmail(any());
    }

    @Test
    void aFailedEmailSendNeverReportsFalseSuccessAndResumesWithoutExecutedApproval() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("failure");
        mockSendEmailToolUse();
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sorry, sending that failed."), MediaType.APPLICATION_JSON));
        when(emailProvider.sendEmail(any())).thenReturn(EmailSendResult.failure("Sending the email failed. Please try again later."));

        ChatResponse chatResponse = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        approve(fx.ownerToken(), fx.org().id(), chatResponse.approvalId());

        ApprovalRequest approval = approvalRequestRepository.findById(chatResponse.approvalId()).orElseThrow();
        assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.FAILED);
    }

    @Test
    void nonMemberCannotApproveAnEmailSend() throws Exception {
        Fixture fx = setUpAgentWithSendEmail("nonmember");
        mockSendEmailToolUse();
        ChatResponse chatResponse = chat(fx.agent().id(), "Please email me the brochure", uniqueIp());
        String outsiderToken = registerAndLogin("emailoutsider" + UUID.randomUUID());

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/approvals/" + chatResponse.approvalId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
        verify(emailProvider, never()).sendEmail(any());
    }
}
