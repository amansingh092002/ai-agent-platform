package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.appointment.Appointment;
import com.aiagent.platform.appointment.AppointmentRepository;
import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.Conversation;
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
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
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
 * The existing Google Calendar / internal appointment booking flow must work completely unchanged
 * when driven from WhatsApp -- no duplicated calendar logic, no WhatsApp-specific booking code
 * (see the phase's explicit section 21 requirement, including its Hindi/English-mixed example
 * customer message). Uses internal, database-backed scheduling (no external Google Calendar
 * connection needed for this assertion, matching {@code ApprovalApiTest}'s identical approach) --
 * the point under test is that {@code book_appointment} produces the exact same {@link
 * Appointment} row regardless of which channel triggered it.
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
        "app.approval.expiration-minutes=30",
})
@AutoConfigureMockMvc
class WhatsAppCalendarIntegrationTest {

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
    private ApprovalRequestRepository approvalRequestRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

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
        org.mockito.Mockito.when(whatsAppApiClient.sendTextMessage(
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenReturn("wamid.OUT");
    }

    @AfterEach
    void tearDown() {
        for (UUID organizationId : createdOrganizationIds) {
            appointmentRepository.findAll().stream()
                    .filter(a -> a.getOrganizationId().equals(organizationId)).forEach(appointmentRepository::delete);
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
                new CreateAgentRequest(name, "d", "You are a scheduling assistant.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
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

    private void enableTools(String token, UUID organizationId, UUID agentId, String... toolNames) throws Exception {
        String tools = List.of(toolNames).stream()
                .map(name -> "{\"toolName\":\"" + name + "\",\"enabled\":true,\"configurationJson\":null}")
                .collect(Collectors.joining(","));
        mockMvc.perform(put("/api/organizations/" + organizationId + "/agents/" + agentId + "/tools")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[" + tools + "]}"))
                .andExpect(status().isOk());
    }

    private String futureBusinessHoursStartTime() {
        ZonedDateTime date = ZonedDateTime.now(ZoneId.of("UTC")).plusDays(1).withHour(16).withMinute(0).withSecond(0).withNano(0);
        while (date.getDayOfWeek().getValue() > 5) {
            date = date.plusDays(1);
        }
        return date.toInstant().toString();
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

    /** The phase's own explicit Hindi/English-mixed example customer message ("Saturday ko 4 baje site visit book kar do."). */
    @Test
    void aHindiEnglishMixedBookingRequestOverWhatsAppFlowsThroughTheExactExistingCalendarToolUnchanged() throws Exception {
        String ownerToken = registerAndLogin("wacal" + UUID.randomUUID());
        OrganizationResponse organization = createOrganization(ownerToken, "WA Calendar Org");
        persistQuota(organization.id());
        AgentResponse agent = createAgent(ownerToken, organization.id(), "WA Calendar Agent");
        enableTools(ownerToken, organization.id(), agent.id(), "book_appointment");
        String phoneNumberId = "PHONE_CAL_" + UUID.randomUUID();
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organization.id());
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId(phoneNumberId);
        connection.setDefaultAgentId(agent.id());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("plain-access-token"));
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        connectionRepository.save(connection);

        String startTime = futureBusinessHoursStartTime();
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        anthropicToolUseResponse("toolu_hi", "book_appointment",
                                "{\"customerName\":\"Ravi Kumar\",\"startTime\":\"" + startTime + "\"}"),
                        MediaType.APPLICATION_JSON));
        mockAnthropicServer.expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicTextResponse("Aapka site visit confirm ho gaya hai!"), MediaType.APPLICATION_JSON));

        String body = textMessagePayload(phoneNumberId, "wamid.HI1." + UUID.randomUUID(), "919876543210", "Saturday ko 4 baje site visit book kar do.");
        mockMvc.perform(post("/api/public/whatsapp/webhook")
                        .contentType(MediaType.APPLICATION_JSON).header("X-Hub-Signature-256", hmacSignature(body)).content(body))
                .andExpect(status().isOk());
        Conversation conversation = conversationRepository
                .findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc(agent.id(), ConversationChannel.WHATSAPP, "whatsapp:919876543210")
                .orElseThrow();
        ApprovalRequest approval = approvalRequestRepository.findAll().stream()
                .filter(a -> a.getConversationId().equals(conversation.getId())).findFirst().orElseThrow();

        mockMvc.perform(post("/api/organizations/" + organization.id() + "/approvals/" + approval.getId() + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk());

        List<Appointment> appointments = appointmentRepository.findAll().stream()
                .filter(a -> a.getOrganizationId().equals(organization.id())).toList();
        assertThat(appointments).hasSize(1);
        assertThat(appointments.get(0).getCustomerName()).isEqualTo("Ravi Kumar");
        org.mockito.Mockito.verify(whatsAppApiClient).sendTextMessage(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(phoneNumberId),
                org.mockito.ArgumentMatchers.eq("919876543210"),
                org.mockito.ArgumentMatchers.eq("Aapka site visit confirm ho gaya hai!"));
    }
}
