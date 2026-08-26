package com.aiagent.platform.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.appointment.BookingResult;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.lead.LeadStatus;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * Proves section 13/14's attribution rules end-to-end against a REAL database: an outcome
 * event's {@code channel} always matches the conversation it actually came from (never guessed),
 * and a conversationId that cannot be resolved leaves the channel {@code null} rather than
 * fabricating one.
 *
 * <p>Deliberately NOT {@code @Transactional}: {@link OutcomeEventService} writes via {@code
 * REQUIRES_NEW} -- a genuinely separate, immediately-committed physical transaction that a test's
 * own transactional rollback cannot reach (and, worse, a cleanup {@code DELETE} issued from
 * INSIDE that same rolled-back test transaction would itself be rolled back too, silently
 * no-op-ing). Every created row is therefore cleaned up explicitly in {@link #cleanUp()},
 * matching the manual-cleanup convention already established by {@code GuardrailPlatformApiTest}/
 * {@code ModelPlanRestrictionTest} for exactly this reason.
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class OutcomeAttributionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private LeadService leadService;

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private OutcomeEventRepository outcomeEventRepository;

    @Autowired
    private com.aiagent.platform.organization.OrganizationRepository organizationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdOrganizationIds = new java.util.ArrayList<>();
    private final List<String> createdUsernames = new java.util.ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (UUID organizationId : createdOrganizationIds) {
            jdbcTemplate.update("DELETE FROM outcome_events WHERE organization_id = ?", organizationId);
        }
        for (UUID organizationId : createdOrganizationIds) {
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

    private Agent createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Attribution Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(com.aiagent.platform.llm.LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.save(agent);
    }

    private Conversation createConversation(UUID organizationId, UUID agentId, ConversationChannel channel) {
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organizationId);
        conversation.setAgentId(agentId);
        conversation.setVisitorId("visitor-" + UUID.randomUUID());
        conversation.setStatus(ConversationStatus.ACTIVE);
        conversation.setChannel(channel);
        return conversationRepository.save(conversation);
    }

    private Instant nextValidBookingSlot() {
        ZonedDateTime candidate = ZonedDateTime.now(ZoneOffset.UTC).plusDays(1).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (candidate.getDayOfWeek() == DayOfWeek.SATURDAY || candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1);
        }
        return candidate.toInstant();
    }

    @Test
    void leadCreatedCarriesTheWhatsAppChannelOfTheConversationItActuallyCameFrom() throws Exception {
        String ownerToken = registerAndLogin("attributionwa" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Attribution WA Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WHATSAPP);

        LeadCaptureOutcome outcome = leadService.captureLead(
                org.id(), agent.getId(), conversation.getId(), "Jane Doe", "jane@example.com", null, null, null, "whatsapp");

        List<OutcomeEvent> events = outcomeEventRepository.findByOrganizationIdAndOutcomeTypeAndSourceId(
                org.id(), OutcomeType.LEAD_CREATED, outcome.lead().getId());
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getChannel()).isEqualTo(ConversationChannel.WHATSAPP);
        assertThat(events.get(0).getAgentId()).isEqualTo(agent.getId());
        assertThat(events.get(0).getConversationId()).isEqualTo(conversation.getId());
    }

    @Test
    void appointmentBookedCarriesTheWebChannelOfTheConversationItActuallyCameFrom() throws Exception {
        String ownerToken = registerAndLogin("attributionweb" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Attribution Web Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);

        BookingResult result = appointmentService.bookAppointment(
                org.id(), agent.getId(), conversation.getId(), "John Doe", "john@example.com", null, nextValidBookingSlot(), "UTC",
                AppointmentConfig.defaults());
        assertThat(result.success()).isTrue();

        List<OutcomeEvent> events = outcomeEventRepository.findByOrganizationIdAndOutcomeTypeAndSourceId(
                org.id(), OutcomeType.APPOINTMENT_BOOKED, result.appointmentId());
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getChannel()).isEqualTo(ConversationChannel.WEB);
    }

    @Test
    void aConversationIdThatDoesNotExistLeavesTheChannelUnknownRatherThanGuessing() throws Exception {
        String ownerToken = registerAndLogin("attributionunknown" + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Attribution Unknown Org");
        Agent agent = createAgent(org.id());
        UUID nonExistentConversationId = UUID.randomUUID();

        LeadCaptureOutcome outcome = leadService.captureLead(
                org.id(), agent.getId(), nonExistentConversationId, "No Conversation", "noconvo@example.com", null, null, null, null);

        List<OutcomeEvent> events = outcomeEventRepository.findByOrganizationIdAndOutcomeTypeAndSourceId(
                org.id(), OutcomeType.LEAD_CREATED, outcome.lead().getId());
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getChannel()).isNull();
    }

    @Test
    void movingALeadToContactedEmitsNoOutcomeEventOnlyQualifiedDoes() throws Exception {
        String username = "attributiontransition" + UUID.randomUUID();
        String ownerToken = registerAndLogin(username);
        OrganizationResponse org = createOrganization(ownerToken, "Attribution Transition Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        LeadCaptureOutcome outcome = leadService.captureLead(
                org.id(), agent.getId(), conversation.getId(), "Transition Lead", "transition@example.com", null, null, null, null);
        long ownerId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();

        leadService.updateStatus(org.id(), outcome.lead().getId(), ownerId, LeadStatus.CONTACTED);
        assertThat(outcomeEventRepository.findByOrganizationIdAndOutcomeTypeAndSourceId(org.id(), OutcomeType.LEAD_QUALIFIED, outcome.lead().getId()))
                .isEmpty();

        leadService.updateStatus(org.id(), outcome.lead().getId(), ownerId, LeadStatus.QUALIFIED);
        assertThat(outcomeEventRepository.findByOrganizationIdAndOutcomeTypeAndSourceId(org.id(), OutcomeType.LEAD_QUALIFIED, outcome.lead().getId()))
                .hasSize(1);
    }
}
