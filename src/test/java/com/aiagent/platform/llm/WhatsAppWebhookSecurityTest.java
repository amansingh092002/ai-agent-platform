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
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppApiClient;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppCredentialStore;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Security coverage of {@code POST /api/public/whatsapp/webhook}: valid signature is accepted and
 * processed, an invalid/missing signature is safely rejected BEFORE any processing (no
 * conversation, no LLM call), and a message for an unrecognized {@code phoneNumberId} is
 * acknowledged (200, never a crash) but silently not routed anywhere.
 *
 * <p>Lives in {@code com.aiagent.platform.llm} (not {@code com.aiagent.platform.whatsapp}) purely
 * for access to {@link AnthropicLlmProvider}'s package-private test constructor -- same reason
 * {@code ApprovalApiTest}/{@code EmailApprovalTest} live here, see their Javadoc. Mirrors {@code
 * ApprovalApiTest}'s established full-chain pattern exactly: a real {@link AnthropicLlmProvider}
 * bound to a mock HTTP server, {@link WhatsAppApiClient} mocked so no automated test ever calls
 * Meta.
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.rate-limit.whatsapp-webhook.max-requests=1000",
        "META_WHATSAPP_APP_SECRET=test-webhook-secret",
        "APP_WHATSAPP_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=",
})
@AutoConfigureMockMvc
class WhatsAppWebhookSecurityTest {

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
    private OrganizationWhatsAppConnectionRepository connectionRepository;

    @Autowired
    private WhatsAppCredentialStore credentialStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private WhatsAppApiClient whatsAppApiClient;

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

    private OrganizationWhatsAppConnection connectWhatsApp(UUID organizationId, UUID defaultAgentId, String phoneNumberId) {
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId(phoneNumberId);
        connection.setDefaultAgentId(defaultAgentId);
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("plain-access-token"));
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        return connectionRepository.save(connection);
    }

    private record Fixture(UUID organizationId, UUID agentId, String phoneNumberId) {
    }

    private Fixture setUpConnectedAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("wasec" + slug + UUID.randomUUID());
        OrganizationResponse organization = createOrganization(ownerToken, "WA Security Org " + slug);
        persistQuota(organization.id());
        AgentResponse agent = createAgent(ownerToken, organization.id(), "WA Security Agent " + slug);
        String phoneNumberId = "PHONE_" + slug + "_" + UUID.randomUUID();
        connectWhatsApp(organization.id(), agent.id(), phoneNumberId);
        return new Fixture(organization.id(), agent.id(), phoneNumberId);
    }

    private String webhookPayload(String phoneNumberId, String messageId, String fromPhone, String text) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"waba1","changes":[{"value":{
                "messaging_product":"whatsapp","metadata":{"phone_number_id":"%s"},
                "contacts":[{"wa_id":"%s"}],
                "messages":[{"from":"%s","id":"%s","timestamp":"1700000000","type":"text","text":{"body":"%s"}}]
                },"field":"messages"}]}]}
                """.formatted(phoneNumberId, fromPhone, fromPhone, messageId, text);
    }

    private String hmacSignature(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec("test-webhook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return "sha256=" + hex;
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void mockPlainTextReply(String text) {
        mockAnthropicServer
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        """
                        {"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-5",
                         "content":[{"type":"text","text":"%s"}],"stop_reason":"end_turn",
                         "usage":{"input_tokens":40,"output_tokens":10}}
                        """.formatted(text),
                        MediaType.APPLICATION_JSON));
    }

    @Test
    void aValidlySignedWebhookIsAcceptedAndProcessed() throws Exception {
        Fixture fx = setUpConnectedAgent("valid");
        mockPlainTextReply("Hello! How can I help?");
        String body = webhookPayload(fx.phoneNumberId(), "wamid.IN1." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", hmacSignature(body))
                        .content(body))
                .andExpect(status().isOk());

        mockAnthropicServer.verify();
        assertThat(conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15551234567"))
                .isPresent();
    }

    @Test
    void anInvalidSignatureIsRejectedBeforeAnyProcessingHappens() throws Exception {
        Fixture fx = setUpConnectedAgent("badsig");
        String body = webhookPayload(fx.phoneNumberId(), "wamid.IN2." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", "sha256=0000000000000000000000000000000000000000000000000000000000000000")
                        .content(body))
                .andExpect(status().isBadRequest());

        org.mockito.Mockito.verifyNoInteractions(whatsAppApiClient);
        assertThat(conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15551234567"))
                .isEmpty();
    }

    @Test
    void aMissingSignatureHeaderIsRejected() throws Exception {
        Fixture fx = setUpConnectedAgent("nosig");
        String body = webhookPayload(fx.phoneNumberId(), "wamid.IN3." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aMessageForAnUnrecognizedPhoneNumberIdIsSafelyAcknowledgedAndDropped() throws Exception {
        String body = webhookPayload("no-such-phone-number-id", "wamid.IN4." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", hmacSignature(body))
                        .content(body))
                .andExpect(status().isOk());

        org.mockito.Mockito.verifyNoInteractions(whatsAppApiClient);
        mockAnthropicServer.verify(); // no expectations registered -- proves no LLM call happened either
    }

    @Test
    void aMessageTargetingOneOrganizationsPhoneNumberCanNeverCreateAConversationInAnotherOrganization() throws Exception {
        Fixture fxA = setUpConnectedAgent("tenanta");
        Fixture fxB = setUpConnectedAgent("tenantb");
        mockPlainTextReply("Reply for tenant A");
        String body = webhookPayload(fxA.phoneNumberId(), "wamid.IN5." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Hub-Signature-256", hmacSignature(body))
                        .content(body))
                .andExpect(status().isOk());

        assertThat(conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fxB.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15551234567"))
                .isEmpty();
    }
}
