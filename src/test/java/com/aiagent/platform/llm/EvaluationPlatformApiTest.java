package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.evaluation.EvaluationResult;
import com.aiagent.platform.evaluation.EvaluationRunner;
import com.aiagent.platform.evaluation.dto.CreateEvaluationCaseRequest;
import com.aiagent.platform.evaluation.dto.CreateEvaluationDatasetRequest;
import com.aiagent.platform.evaluation.dto.EvaluationDatasetResponse;
import com.aiagent.platform.evaluation.dto.EvaluationResultResponse;
import com.aiagent.platform.evaluation.dto.EvaluationRunResponse;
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
 * End-to-end coverage of the Evaluation Lab through the REAL organization-scoped APIs (same
 * fixture pattern as {@code EmailApprovalTest}, and in this same package for the same reason --
 * {@link AnthropicLlmProvider}'s mock-HTTP-server test constructor is package-private) -- a
 * dataset/case is created, run through {@link EvaluationRunner} (which executes the REAL {@code
 * ChatService.sendMessage(..., dryRun=true)} pipeline, never a second lighter-weight runtime),
 * and the resulting {@link EvaluationResult} is checked. The central safety property under test:
 * a case whose input triggers {@code send_email} (auto-executed, no approval) still never calls
 * the real {@link EmailProvider} -- proving {@code dryRun} genuinely reaches the tool.
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=20",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class EvaluationPlatformApiTest {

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

    private String anthropicToolUseResponse(String toolCallId, String toolName, String argumentsJson) {
        return """
                {"id":"msg_tool_use","type":"message","role":"assistant","model":"claude-sonnet-5",
                 "content":[{"type":"tool_use","id":"%s","name":"%s","input":%s}],"stop_reason":"tool_use",
                 "usage":{"input_tokens":50,"output_tokens":20}}
                """.formatted(toolCallId, toolName, argumentsJson);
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

    private void enableAndAutoExecute(String accessToken, UUID organizationId, UUID agentId, String toolName) throws Exception {
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[{\"toolName\":\"" + toolName + "\",\"enabled\":true,\"configurationJson\":null}]}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools/" + toolName)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policy\":\"AUTO_EXECUTE\"}"))
                .andExpect(status().isOk());
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("eval" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Eval Org " + slug);
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id(), "Eval Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    @Test
    void runningADatasetExecutesEachCaseThroughTheRealRuntimeAndNeverCallsTheRealEmailProvider() throws Exception {
        Fixture fx = setUpAgent("email");
        enableAndAutoExecute(fx.ownerToken(), fx.org().id(), fx.agent().id(), "send_email");

        MvcResult datasetResult = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateEvaluationDatasetRequest(fx.agent().id(), "Email regression", "send_email safety"))))
                .andExpect(status().isOk())
                .andReturn();
        EvaluationDatasetResponse dataset =
                objectMapper.readValue(datasetResult.getResponse().getContentAsString(), EvaluationDatasetResponse.class);

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets/" + dataset.id() + "/cases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateEvaluationCaseRequest("Please email me the brochure", "send_email", null, null, null, null, null, null, false, null, null, null, null, null, false, null, null, null, null, null, null, null, null, null, null))))
                .andExpect(status().isOk());

        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_1", "send_email",
                                "{\"recipient\":\"jane@example.com\",\"subject\":\"Brochure\",\"body\":\"Here it is.\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Sent!"), MediaType.APPLICATION_JSON));

        MvcResult runResult = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets/" + dataset.id() + "/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        EvaluationRunResponse run = objectMapper.readValue(runResult.getResponse().getContentAsString(), EvaluationRunResponse.class);

        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(run.totalCases()).isEqualTo(1);
        assertThat(run.passed()).isEqualTo(1);
        verify(emailProvider, never()).sendEmail(any());

        MvcResult resultsResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/evaluations/runs/" + run.id() + "/results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        List<EvaluationResultResponse> results =
                List.of(objectMapper.readValue(resultsResult.getResponse().getContentAsString(), EvaluationResultResponse[].class));
        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo("PASS");
        assertThat(results.get(0).traceId()).isNotNull();
    }

    @Test
    void aMemberWithoutEvaluationManagePermissionCannotRunADataset() throws Exception {
        Fixture fx = setUpAgent("perm");
        MvcResult datasetResult = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateEvaluationDatasetRequest(fx.agent().id(), "D", null))))
                .andExpect(status().isOk())
                .andReturn();
        EvaluationDatasetResponse dataset =
                objectMapper.readValue(datasetResult.getResponse().getContentAsString(), EvaluationDatasetResponse.class);

        String outsiderToken = registerAndLogin("evaloutsider" + UUID.randomUUID());
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets/" + dataset.id() + "/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + outsiderToken))
                .andExpect(status().isNotFound());
    }
}
