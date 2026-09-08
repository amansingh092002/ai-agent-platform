package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.evaluation.dto.CreateEvaluationCaseRequest;
import com.aiagent.platform.evaluation.dto.CreateEvaluationDatasetRequest;
import com.aiagent.platform.evaluation.dto.EvaluationDatasetResponse;
import com.aiagent.platform.evaluation.dto.EvaluationResultResponse;
import com.aiagent.platform.evaluation.dto.EvaluationRunResponse;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.router.ModelTier;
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
 * End-to-end proof that {@code EvaluationCase.expectedModelTier} is checked against the REAL
 * routed turn's trace (via {@code EvaluationScorer}'s new tier-check block), not a second,
 * independently-computed value -- same fixture pattern as {@code EvaluationPlatformApiTest}, and
 * in this same package for the same reason ({@link AnthropicLlmProvider}'s mock-HTTP test
 * constructor is package-private).
 */
@SpringBootTest(properties = {
        "app.rate-limit.public-chat.max-requests=20",
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class ModelEvaluationIntegrationTest {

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
        // FIXED mode (the entity default), claude-sonnet-5 -- BALANCED tier in the application.yaml catalog.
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

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("modeleval" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Model Eval Org " + slug);
        persistQuota(org.id());
        AgentResponse agent = createAgent(ownerToken, org.id(), "Model Eval Agent " + slug);
        return new Fixture(ownerToken, org, agent);
    }

    private EvaluationDatasetResponse createDataset(Fixture fx) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateEvaluationDatasetRequest(fx.agent().id(), "Model tier regression", "expectedModelTier check"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), EvaluationDatasetResponse.class);
    }

    private void addCase(Fixture fx, UUID datasetId, ModelTier expectedTier) throws Exception {
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets/" + datasetId + "/cases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateEvaluationCaseRequest("What are your hours?", null, null, null, null, null, null, null, false, expectedTier, null, null, null, null, false, null, null, null, null, null, null, null, null, null, null))))
                .andExpect(status().isOk());
    }

    private EvaluationRunResponse runDataset(Fixture fx, UUID datasetId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/evaluations/datasets/" + datasetId + "/run")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), EvaluationRunResponse.class);
    }

    private List<EvaluationResultResponse> results(Fixture fx, UUID runId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/evaluations/runs/" + runId + "/results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        return List.of(objectMapper.readValue(result.getResponse().getContentAsString(), EvaluationResultResponse[].class));
    }

    @Test
    void aCaseExpectingTheTierThatWasActuallyRoutedPasses() throws Exception {
        Fixture fx = setUpAgent("match");
        EvaluationDatasetResponse dataset = createDataset(fx);
        addCase(fx, dataset.id(), ModelTier.BALANCED);
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("We're open 9 to 5."), MediaType.APPLICATION_JSON));

        EvaluationRunResponse run = runDataset(fx, dataset.id());

        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(run.passed()).isEqualTo(1);
        assertThat(run.failed()).isEqualTo(0);
        List<EvaluationResultResponse> results = results(fx, run.id());
        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo("PASS");
    }

    @Test
    void aCaseExpectingADifferentTierThanWhatWasActuallyRoutedFails() throws Exception {
        Fixture fx = setUpAgent("mismatch");
        EvaluationDatasetResponse dataset = createDataset(fx);
        // The agent's own configured model (claude-sonnet-5, FIXED mode) is BALANCED -- expecting
        // PREMIUM here can never match, proving the scorer checks the REAL routed decision.
        addCase(fx, dataset.id(), ModelTier.PREMIUM);
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("We're open 9 to 5."), MediaType.APPLICATION_JSON));

        EvaluationRunResponse run = runDataset(fx, dataset.id());

        assertThat(run.passed()).isEqualTo(0);
        assertThat(run.failed()).isEqualTo(1);
        List<EvaluationResultResponse> results = results(fx, run.id());
        assertThat(results.get(0).status()).isEqualTo("FAIL");
        assertThat(results.get(0).failureReason()).containsIgnoringCase("tier");
    }
}
