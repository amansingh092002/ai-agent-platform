package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.voice.AgentVoiceConfig;
import com.aiagent.platform.voice.AgentVoiceConfigRepository;
import com.aiagent.platform.voice.OrganizationVoiceConnection;
import com.aiagent.platform.voice.OrganizationVoiceConnectionRepository;
import com.aiagent.platform.voice.TwilioApiClient;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import com.aiagent.platform.voice.VoiceProviderType;
import com.aiagent.platform.voice.VoiceSession;
import com.aiagent.platform.voice.VoiceSessionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end proof that turning {@code app.voice.call-summary.enabled} on actually populates
 * {@code VoiceSession.summary} via a real (mocked-HTTP) LLM call once a call's status callback
 * finalizes it -- see {@code VoiceCallSummaryServiceTest} for the unit-level behavior and {@code
 * VoiceInboundCallTest} for the (feature-off, default) inbound call round trip this scenario
 * builds on. Lives in {@code com.aiagent.platform.llm} for the same {@link
 * AnthropicLlmProvider} package-private test constructor reason as its sibling.
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.rate-limit.voice-webhook.max-requests=1000",
        "app.voice.call-summary.enabled=true",
        "TWILIO_AUTH_TOKEN=test-twilio-auth-token",
        "TWILIO_WEBHOOK_BASE_URL=https://voice.test.example.com",
})
@AutoConfigureMockMvc
class VoiceCallSummaryEndToEndTest {

    private static final String AUTH_TOKEN = "test-twilio-auth-token";
    private static final String BASE_URL = "https://voice.test.example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository llmUsageRecordRepository;

    @Autowired
    private OrganizationVoiceConnectionRepository connectionRepository;

    @Autowired
    private AgentVoiceConfigRepository agentVoiceConfigRepository;

    @Autowired
    private VoiceSessionRepository voiceSessionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TwilioApiClient twilioApiClient;

    @TestBean(methodName = "createRealProviderBoundToAMockHttpServer")
    private AnthropicLlmProvider anthropicLlmProvider;

    private static MockRestServiceServer mockAnthropicServer;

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
            connectionRepository.findByOrganizationId(organizationId).ifPresent(connectionRepository::delete);
            quotaRepository.findByOrganizationId(organizationId).ifPresent(quotaRepository::delete);
            llmUsageRecordRepository.findByOrganizationId(organizationId).forEach(llmUsageRecordRepository::delete);
            organizationRepository.findById(organizationId).ifPresent(organizationRepository::delete);
        }
        createdOrganizationIds.clear();
        createdUsernames.forEach(username -> userRepository.findByUsernameOrEmail(username).ifPresent(userRepository::delete));
        createdUsernames.clear();
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

    private String registerAndLogin(String username) throws Exception {
        createdUsernames.add(username);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(username, username + "@example.com", "password123"))))
                .andExpect(status().isCreated());
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(username, "password123"))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AuthTokenResponse.class).accessToken();
    }

    private OrganizationResponse createOrganization(String token, String name) throws Exception {
        var result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        OrganizationResponse organization = objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
        createdOrganizationIds.add(organization.id());
        return organization;
    }

    private AgentResponse createAgent(String token, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request =
                new CreateAgentRequest(name, "d", "You are a helpful assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
        var result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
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

    private record Fixture(UUID organizationId, UUID agentId, String businessPhoneNumber) {
    }

    private Fixture setUpConnectedVoiceAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("voicesummary" + slug + UUID.randomUUID());
        OrganizationResponse organization = createOrganization(ownerToken, "Voice Summary Org " + slug);
        persistQuota(organization.id());
        AgentResponse agent = createAgent(ownerToken, organization.id(), "Voice Summary Agent " + slug);
        String businessPhoneNumber = "+1555" + String.format("%07d", Math.abs(UUID.randomUUID().hashCode()) % 10_000_000);

        OrganizationVoiceConnection connection = new OrganizationVoiceConnection();
        connection.setOrganizationId(organization.id());
        connection.setProvider(VoiceProviderType.TWILIO);
        connection.setPhoneNumber(businessPhoneNumber);
        connection.setDefaultAgentId(agent.id());
        connection.setStatus(VoiceConnectionStatus.CONNECTED);
        connectionRepository.save(connection);

        AgentVoiceConfig config = new AgentVoiceConfig();
        config.setAgentId(agent.id());
        config.setVoiceEnabled(true);
        config.setTranscriptStorageEnabled(true);
        agentVoiceConfigRepository.save(config);

        return new Fixture(organization.id(), agent.id(), businessPhoneNumber);
    }

    private void mockPlainTextReply(String text) {
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        """
                        {"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-5",
                         "content":[{"type":"text","text":"%s"}],"stop_reason":"end_turn",
                         "usage":{"input_tokens":40,"output_tokens":10}}
                        """.formatted(text),
                        MediaType.APPLICATION_JSON));
    }

    private String twilioSignature(String fullUrl, Map<String, String> formParams) {
        try {
            StringBuilder data = new StringBuilder(fullUrl);
            for (Map.Entry<String, String> entry : new TreeMap<>(formParams).entrySet()) {
                data.append(entry.getKey()).append(entry.getValue() == null ? "" : entry.getValue());
            }
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(AUTH_TOKEN.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            byte[] digest = mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private MockHttpServletRequestBuilder signedVoicePost(String pathAndQuery, Map<String, String> formParams) {
        MockHttpServletRequestBuilder builder = post(pathAndQuery);
        formParams.forEach(builder::param);
        String requestPath = pathAndQuery.contains("?") ? pathAndQuery.substring(0, pathAndQuery.indexOf('?')) : pathAndQuery;
        String queryString = pathAndQuery.contains("?") ? pathAndQuery.substring(pathAndQuery.indexOf('?') + 1) : null;
        String fullUrl = BASE_URL + requestPath + (queryString == null ? "" : "?" + queryString);
        return builder.header("X-Twilio-Signature", twilioSignature(fullUrl, formParams));
    }

    @Test
    void aCompletedCallWithTurnsGetsASummaryPopulatedFromABoundedSecondLlmCall() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("done");
        String callSid = "CA" + UUID.randomUUID();
        Map<String, String> incomingParams = new LinkedHashMap<>();
        incomingParams.put("CallSid", callSid);
        incomingParams.put("From", "+15551239999");
        incomingParams.put("To", fx.businessPhoneNumber());
        mockMvc.perform(signedVoicePost("/api/public/voice/incoming", incomingParams)).andExpect(status().isOk());

        // Both the conversational turn's reply AND the post-call summary's LLM call must be
        // registered before the first real request fires -- see VoiceInboundCallTest's identical note.
        mockPlainTextReply("We're open nine to five.");
        mockPlainTextReply("The caller asked about business hours and was told nine to five. No follow-up needed.");
        Map<String, String> gatherParams = new LinkedHashMap<>();
        gatherParams.put("CallSid", callSid);
        gatherParams.put("SpeechResult", "What are your hours?");
        mockMvc.perform(signedVoicePost("/api/public/voice/gather?sessionId="
                        + voiceSessionRepository.findByExternalCallId(callSid).orElseThrow().getId() + "&silentRetryCount=0", gatherParams))
                .andExpect(status().isOk());

        Map<String, String> statusParams = new LinkedHashMap<>();
        statusParams.put("CallSid", callSid);
        statusParams.put("CallStatus", "completed");
        mockMvc.perform(signedVoicePost("/api/public/voice/status", statusParams)).andExpect(status().isOk());

        VoiceSession session = voiceSessionRepository.findByExternalCallId(callSid).orElseThrow();
        assertThat(session.getSummary()).isNotBlank();
        assertThat(session.getSummary()).contains("business hours");
    }
}
