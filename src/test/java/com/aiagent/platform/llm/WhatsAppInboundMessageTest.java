package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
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
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppApiClient;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppCredentialStore;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
import java.nio.charset.StandardCharsets;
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
 * Inbound message normalization end to end: a text message reaches the real {@code ChatService}
 * pipeline and produces a stable, channel-tagged conversation; a second text message from the
 * SAME phone reuses that same conversation (never a fresh one per message, unlike the web
 * channel's random-visitor-per-null-conversationId default); and an unsupported message type
 * (e.g. an image) is safely acknowledged with a generic reply -- never crashes the webhook, never
 * reaches the LLM at all.
 *
 * <p>Lives in {@code com.aiagent.platform.llm} for access to {@link AnthropicLlmProvider}'s
 * package-private test constructor -- see {@code ApprovalApiTest}'s Javadoc.
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
        "app.rate-limit.whatsapp-webhook.max-requests=1000",
        "META_WHATSAPP_APP_SECRET=test-webhook-secret",
        "APP_WHATSAPP_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=",
})
@AutoConfigureMockMvc
class WhatsAppInboundMessageTest {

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
        when(whatsAppApiClient.sendTextMessage(anyString(), anyString(), anyString(), anyString())).thenReturn("wamid.OUT1");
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

    private String textMessagePayload(String phoneNumberId, String messageId, String fromPhone, String text) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"waba1","changes":[{"value":{
                "messaging_product":"whatsapp","metadata":{"phone_number_id":"%s"},
                "contacts":[{"wa_id":"%s"}],
                "messages":[{"from":"%s","id":"%s","timestamp":"1700000000","type":"text","text":{"body":"%s"}}]
                },"field":"messages"}]}]}
                """.formatted(phoneNumberId, fromPhone, fromPhone, messageId, text);
    }

    private String imageMessagePayload(String phoneNumberId, String messageId, String fromPhone) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"waba1","changes":[{"value":{
                "messaging_product":"whatsapp","metadata":{"phone_number_id":"%s"},
                "contacts":[{"wa_id":"%s"}],
                "messages":[{"from":"%s","id":"%s","timestamp":"1700000000","type":"image","image":{"id":"media123"}}]
                },"field":"messages"}]}]}
                """.formatted(phoneNumberId, fromPhone, fromPhone, messageId);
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
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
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

    private record Fixture(UUID organizationId, UUID agentId, String phoneNumberId) {
    }

    private Fixture setUpConnectedAgent(String slug) throws Exception {
        String ownerToken = registerAndLogin("wamsg" + slug + UUID.randomUUID());
        OrganizationResponse organization = createOrganization(ownerToken, "WA Inbound Org " + slug);
        persistQuota(organization.id());
        AgentResponse agent = createAgent(ownerToken, organization.id(), "WA Inbound Agent " + slug);
        String phoneNumberId = "PHONE_" + slug + "_" + UUID.randomUUID();
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organization.id());
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId(phoneNumberId);
        connection.setDefaultAgentId(agent.id());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("plain-access-token"));
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
        return new Fixture(organization.id(), agent.id(), phoneNumberId);
    }

    @Test
    void aTextMessageCreatesAConversationAndPersistsBothTheUserAndAssistantMessages() throws Exception {
        Fixture fx = setUpConnectedAgent("basic");
        mockPlainTextReply("Hello! How can I help you today?");
        String body = textMessagePayload(fx.phoneNumberId(), "wamid.M1." + UUID.randomUUID(), "15551234567", "Hi there");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", hmacSignature(body)).content(body))
                .andExpect(status().isOk());

        Conversation conversation = conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15551234567")
                .orElseThrow();
        assertThat(conversation.getChannel()).isEqualTo(ConversationChannel.WHATSAPP);
        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversation.getId())).hasSize(2);
        verify(whatsAppApiClient).sendTextMessage(anyString(), eq(fx.phoneNumberId()), eq("15551234567"), anyString());
    }

    @Test
    void aSecondMessageFromTheSamePhoneReusesTheSameConversationRatherThanCreatingAFreshOne() throws Exception {
        Fixture fx = setUpConnectedAgent("reuse");
        // Both rounds' expectations must be registered BEFORE the first real request fires --
        // MockRestServiceServer refuses further expect(...) calls once actual requests have
        // started, even across separate MockMvc calls (see ApprovalApiTest's identical note).
        mockPlainTextReply("A reply");
        mockPlainTextReply("Another reply");
        String firstBody = textMessagePayload(fx.phoneNumberId(), "wamid.R1." + UUID.randomUUID(), "15557654321", "First message");
        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", hmacSignature(firstBody)).content(firstBody))
                .andExpect(status().isOk());

        String secondBody = textMessagePayload(fx.phoneNumberId(), "wamid.R2." + UUID.randomUUID(), "15557654321", "Second message");
        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", hmacSignature(secondBody)).content(secondBody))
                .andExpect(status().isOk());

        List<Conversation> allMatchingConversations = new ArrayList<>();
        conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15557654321")
                .ifPresent(allMatchingConversations::add);
        assertThat(allMatchingConversations).hasSize(1);
        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(allMatchingConversations.get(0).getId())).hasSize(4);
    }

    @Test
    void anUnsupportedMessageTypeIsSafelyAcknowledgedWithAGenericReplyAndNeverReachesTheLlm() throws Exception {
        Fixture fx = setUpConnectedAgent("unsupported");
        String body = imageMessagePayload(fx.phoneNumberId(), "wamid.IMG1." + UUID.randomUUID(), "15551112222");

        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", hmacSignature(body)).content(body))
                .andExpect(status().isOk());

        mockAnthropicServer.verify(); // no expectations were registered -- proves the LLM was never called
        verify(whatsAppApiClient).sendTextMessage(anyString(), eq(fx.phoneNumberId()), eq("15551112222"), anyString());
        assertThat(conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(fx.agentId(), ConversationChannel.WHATSAPP, "whatsapp:15551112222"))
                .isEmpty(); // no conversation/chat pipeline was ever entered for an unsupported type
    }
}
