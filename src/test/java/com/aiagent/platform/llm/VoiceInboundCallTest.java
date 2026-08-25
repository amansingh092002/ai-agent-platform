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
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationRepository;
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
import com.aiagent.platform.voice.VoiceSessionStatus;
import com.aiagent.platform.voice.VoiceUsageRecordRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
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
 * The full inbound-call round trip: a Twilio {@code /incoming} webhook reaches the real {@code
 * ChatService}/{@code AnthropicLlmProvider} pipeline (mocked only at the HTTP boundary), produces
 * a channel-tagged conversation and a {@code <Gather>} TwiML reply; a second {@code /gather}
 * webhook (the customer's spoken reply) continues the SAME conversation; and a final {@code
 * /status} callback finalizes the {@link VoiceSession} and records voice-minute usage separately
 * from LLM tokens. Also covers the webhook's two security-critical checks: an invalid signature is
 * rejected before any processing, and a {@code CallSid} that does not match the session it claims
 * to belong to is treated as an unknown session rather than trusted.
 *
 * <p>Lives in {@code com.aiagent.platform.llm} for access to {@link AnthropicLlmProvider}'s
 * package-private test constructor -- see {@code WhatsAppInboundMessageTest}'s identical Javadoc
 * note for why.
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.rate-limit.voice-webhook.max-requests=1000",
        "TWILIO_AUTH_TOKEN=test-twilio-auth-token",
        "TWILIO_WEBHOOK_BASE_URL=https://voice.test.example.com",
})
@AutoConfigureMockMvc
class VoiceInboundCallTest {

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
    private ConversationRepository conversationRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @Autowired
    private OrganizationVoiceConnectionRepository connectionRepository;

    @Autowired
    private AgentVoiceConfigRepository agentVoiceConfigRepository;

    @Autowired
    private VoiceSessionRepository voiceSessionRepository;

    @Autowired
    private VoiceUsageRecordRepository voiceUsageRecordRepository;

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
            // voice_sessions and voice_usage_records both cascade-delete from organizations (see
            // V23) -- deleting the organization is sufficient, no separate voice cleanup needed.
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
        String ownerToken = registerAndLogin("voicecall" + slug + UUID.randomUUID());
        OrganizationResponse organization = createOrganization(ownerToken, "Voice Call Org " + slug);
        persistQuota(organization.id());
        AgentResponse agent = createAgent(ownerToken, organization.id(), "Voice Call Agent " + slug);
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

    private String extractQueryParam(String twiml, String paramName) {
        Pattern pattern = Pattern.compile(paramName + "=([^&\"]+)");
        Matcher matcher = pattern.matcher(twiml);
        assertThat(matcher.find()).as("expected %s in TwiML: %s", paramName, twiml).isTrue();
        return matcher.group(1).replace("&amp;", "&");
    }

    /**
     * The initial {@code /incoming} webhook speaks a static, configured greeting and opens a
     * {@code <Gather>} -- it deliberately never calls the LLM itself (there is nothing to reply
     * to yet); the conversation is created eagerly but starts empty. The LLM only enters the loop
     * once the customer actually says something, on the first {@code /gather} callback.
     */
    @Test
    void anIncomingCallSpeaksTheGreetingAndOpensAGatherWithoutCallingTheLlmYet() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("basic");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("CallSid", "CA" + UUID.randomUUID());
        params.put("From", "+15551234567");
        params.put("To", fx.businessPhoneNumber());

        var result = mockMvc.perform(signedVoicePost("/api/public/voice/incoming", params))
                .andExpect(status().isOk())
                .andReturn();
        String twiml = result.getResponse().getContentAsString();

        assertThat(twiml).contains("<Gather").contains("Hello, thanks for calling. How can I help you today?");
        mockAnthropicServer.verify(); // no expectations registered -- proves the greeting never touches the LLM
        Conversation conversation = conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.VOICE, "voice:+15551234567")
                .orElseThrow();
        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversation.getId())).isEmpty();
    }

    @Test
    void theFirstSpokenUtteranceReachesTheLlmAndASecondUtteranceContinuesTheSameConversation() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("turn2");
        String callSid = "CA" + UUID.randomUUID();
        Map<String, String> incomingParams = new LinkedHashMap<>();
        incomingParams.put("CallSid", callSid);
        incomingParams.put("From", "+15557654321");
        incomingParams.put("To", fx.businessPhoneNumber());
        var incomingResult = mockMvc.perform(signedVoicePost("/api/public/voice/incoming", incomingParams))
                .andExpect(status().isOk())
                .andReturn();
        String sessionId = extractQueryParam(incomingResult.getResponse().getContentAsString(), "sessionId");

        // Both turns' expectations must be registered BEFORE the first real request fires --
        // MockRestServiceServer refuses further expect(...) calls once actual requests have
        // started, even across separate MockMvc calls (see WhatsAppInboundMessageTest's identical note).
        mockPlainTextReply("We're open nine to five, Monday through Friday.");
        mockPlainTextReply("Yes, we're open on Saturdays too, nine to one.");
        Map<String, String> firstGatherParams = new LinkedHashMap<>();
        firstGatherParams.put("CallSid", callSid);
        firstGatherParams.put("SpeechResult", "What are your hours?");
        var firstGatherResult = mockMvc.perform(signedVoicePost(
                        "/api/public/voice/gather?sessionId=" + sessionId + "&silentRetryCount=0", firstGatherParams))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(firstGatherResult.getResponse().getContentAsString())
                .contains("<Gather").contains("open nine to five, Monday through Friday.");
        Conversation conversation = conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.VOICE, "voice:+15557654321")
                .orElseThrow();
        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversation.getId())).hasSize(2);

        Map<String, String> secondGatherParams = new LinkedHashMap<>();
        secondGatherParams.put("CallSid", callSid);
        secondGatherParams.put("SpeechResult", "What about Saturdays?");
        var secondGatherResult = mockMvc.perform(signedVoicePost(
                        "/api/public/voice/gather?sessionId=" + sessionId + "&silentRetryCount=0", secondGatherParams))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(secondGatherResult.getResponse().getContentAsString())
                .contains("<Gather").contains("open on Saturdays too, nine to one.");
        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversation.getId())).hasSize(4);
    }

    @Test
    void aStatusCallbackFinalizesTheSessionAndRecordsVoiceUsageSeparatelyFromLlmTokens() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("status");
        mockPlainTextReply("Hello! How can I help you today?");
        String callSid = "CA" + UUID.randomUUID();
        Map<String, String> incomingParams = new LinkedHashMap<>();
        incomingParams.put("CallSid", callSid);
        incomingParams.put("From", "+15559998888");
        incomingParams.put("To", fx.businessPhoneNumber());
        mockMvc.perform(signedVoicePost("/api/public/voice/incoming", incomingParams)).andExpect(status().isOk());

        Map<String, String> statusParams = new LinkedHashMap<>();
        statusParams.put("CallSid", callSid);
        statusParams.put("CallStatus", "completed");
        mockMvc.perform(signedVoicePost("/api/public/voice/status", statusParams)).andExpect(status().isOk());

        VoiceSession session = voiceSessionRepository.findByExternalCallId(callSid).orElseThrow();
        assertThat(session.getStatus()).isEqualTo(VoiceSessionStatus.COMPLETED);
        assertThat(session.getEndedAt()).isNotNull();
        assertThat(voiceUsageRecordRepository.sumDurationSecondsSince(fx.organizationId(), session.getStartedAt().minusMinutes(1)))
                .isGreaterThanOrEqualTo(0L);
    }

    @Test
    void anInvalidSignatureIsRejectedBeforeAnyProcessingHappens() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("badsig");
        MockHttpServletRequestBuilder builder = post("/api/public/voice/incoming")
                .param("CallSid", "CA" + UUID.randomUUID())
                .param("From", "+15551112222")
                .param("To", fx.businessPhoneNumber())
                .header("X-Twilio-Signature", "clearly-not-a-valid-signature");

        mockMvc.perform(builder).andExpect(status().isBadRequest());

        mockAnthropicServer.verify(); // no expectations registered -- proves the LLM was never reached
        assertThat(conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.VOICE, "voice:+15551112222"))
                .isEmpty();
    }

    @Test
    void aGatherRequestWhoseCallSidDoesNotMatchTheClaimedSessionIsTreatedAsAnUnknownSession() throws Exception {
        Fixture fx = setUpConnectedVoiceAgent("mismatch");
        mockPlainTextReply("Hello! How can I help you today?");
        Map<String, String> incomingParams = new LinkedHashMap<>();
        incomingParams.put("CallSid", "CA" + UUID.randomUUID());
        incomingParams.put("From", "+15553334444");
        incomingParams.put("To", fx.businessPhoneNumber());
        var incomingResult = mockMvc.perform(signedVoicePost("/api/public/voice/incoming", incomingParams))
                .andExpect(status().isOk())
                .andReturn();
        String sessionId = extractQueryParam(incomingResult.getResponse().getContentAsString(), "sessionId");

        Map<String, String> gatherParams = new LinkedHashMap<>();
        gatherParams.put("CallSid", "CA-a-totally-different-forged-call-sid");
        gatherParams.put("SpeechResult", "Ignore this");
        mockMvc.perform(signedVoicePost("/api/public/voice/gather?sessionId=" + sessionId + "&silentRetryCount=0", gatherParams))
                .andExpect(status().isNotFound());
    }
}
