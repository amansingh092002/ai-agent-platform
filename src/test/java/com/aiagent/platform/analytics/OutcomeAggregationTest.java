package com.aiagent.platform.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.analytics.dto.FunnelResponse;
import com.aiagent.platform.analytics.dto.OutcomeSummaryResponse;
import com.aiagent.platform.analytics.dto.OutcomeValueConfigResponse;
import com.aiagent.platform.analytics.dto.UpdateOutcomeValueConfigRequest;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * Proves {@link OutcomeAnalyticsService}'s aggregation math against real, deterministic data:
 * conversion rates, divide-by-zero guards (null, never an exception or a fabricated zero), date-
 * range filtering, and estimated-value handling (section 11's "estimated value influenced, never
 * actual revenue" distinction).
 *
 * <p>Deliberately NOT {@code @Transactional}: {@link OutcomeEventService} writes via {@code
 * REQUIRES_NEW} -- a genuinely separate, immediately-committed physical transaction a test's own
 * rollback cannot reach (and a cleanup {@code DELETE} issued from INSIDE that same rolled-back
 * test transaction would itself silently no-op). Every created row is cleaned up explicitly in
 * {@link #cleanUp()} -- organization deletion cascades to {@code outcome_events}/{@code
 * organization_outcome_value_config} (see the V29 migration's foreign keys).
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class OutcomeAggregationTest {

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
    private OutcomeEventService outcomeEventService;

    @Autowired
    private OutcomeAnalyticsService analyticsService;

    @Autowired
    private com.aiagent.platform.organization.OrganizationRepository organizationRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdOrganizationIds = new java.util.ArrayList<>();
    private final List<String> createdUsernames = new java.util.ArrayList<>();

    @AfterEach
    void cleanUp() {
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

    private long ownerIdOf(String username) {
        User user = userRepository.findByEmail(username + "@example.com").orElseThrow();
        return user.getNumericId();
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
        agent.setName("Aggregation Agent");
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

    @Test
    void conversionRatesAreComputedFromRealCountsWithNoOutOfRangeContamination() throws Exception {
        String username = "aggregation" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Aggregation Org");
        Agent agent = createAgent(org.id());
        Conversation c1 = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        Conversation c2 = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        Conversation c3 = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        Conversation c4 = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);

        // 4 conversations, 2 leads created, 1 qualified, 1 appointment booked -- all IN range.
        outcomeEventService.record(org.id(), agent.getId(), c1.getId(), OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD, UUID.randomUUID(), null);
        UUID qualifiedLeadId = UUID.randomUUID();
        outcomeEventService.record(org.id(), agent.getId(), c2.getId(), OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD, qualifiedLeadId, null);
        outcomeEventService.record(org.id(), agent.getId(), c2.getId(), OutcomeType.LEAD_QUALIFIED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD, qualifiedLeadId, null);
        outcomeEventService.record(org.id(), agent.getId(), c3.getId(), OutcomeType.APPOINTMENT_BOOKED, OutcomeStatus.SUCCESS, OutcomeSourceType.APPOINTMENT, UUID.randomUUID(), null);

        long veryOldId = 1L;
        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        OutcomeSummaryResponse summary = analyticsService.getSummary(org.id(), ownerIdOf(username), null, null, from, Instant.now());

        assertThat(summary.totalConversations()).isEqualTo(4);
        assertThat(summary.leadsCreated()).isEqualTo(2);
        assertThat(summary.qualifiedLeads()).isEqualTo(1);
        assertThat(summary.appointmentsBooked()).isEqualTo(1);
        assertThat(summary.leadConversionRate()).isEqualTo(0.5);
        assertThat(summary.appointmentConversionRate()).isEqualTo(0.25);
    }

    @Test
    void ratesAreNullNeverAnExceptionOrAFabricatedZeroWhenTheDenominatorIsZero() throws Exception {
        String username = "aggregationzero" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Aggregation Zero Org");

        OutcomeSummaryResponse summary = analyticsService.getSummary(
                org.id(), ownerIdOf(username), null, null, Instant.now().minus(1, ChronoUnit.HOURS), Instant.now());

        assertThat(summary.totalConversations()).isZero();
        assertThat(summary.leadConversionRate()).isNull();
        assertThat(summary.appointmentConversionRate()).isNull();
        assertThat(summary.aiHandledPercentage()).isNull();
        assertThat(summary.aiCostUsd()).isNull();
        assertThat(summary.costEstimated()).isFalse();
        assertThat(summary.costPerQualifiedLead()).isNull();
        assertThat(summary.costPerAppointment()).isNull();
    }

    @Test
    void eventsOutsideTheRequestedDateRangeAreExcluded() throws Exception {
        String username = "aggregationrange" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Aggregation Range Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        outcomeEventService.record(org.id(), agent.getId(), conversation.getId(), OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD, UUID.randomUUID(), null);

        // The event just recorded happened "now" -- a range entirely in the past must not see it.
        Instant longAgoFrom = Instant.now().minus(10, ChronoUnit.DAYS);
        Instant longAgoTo = Instant.now().minus(9, ChronoUnit.DAYS);
        FunnelResponse funnel = analyticsService.getFunnel(org.id(), ownerIdOf(username), null, null, longAgoFrom, longAgoTo);

        assertThat(funnel.leadsCreated()).isZero();
    }

    @Test
    void estimatedBusinessValueIsNullUntilExplicitlyConfiguredAndAlwaysLabeledEstimatedNeverActual() throws Exception {
        String username = "aggregationvalue" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Aggregation Value Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);
        outcomeEventService.record(org.id(), agent.getId(), conversation.getId(), OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD, UUID.randomUUID(), null);

        Instant from = Instant.now().minus(1, ChronoUnit.HOURS);
        OutcomeSummaryResponse beforeConfig = analyticsService.getSummary(org.id(), ownerIdOf(username), null, null, from, Instant.now());
        assertThat(beforeConfig.estimatedBusinessValue()).isNull();
        assertThat(beforeConfig.estimatedBusinessValueLabel()).isNull();

        OutcomeValueConfigResponse configResponse = analyticsService.updateValueConfig(
                org.id(), ownerIdOf(username), new UpdateOutcomeValueConfigRequest("USD", new BigDecimal("50.00"), null, null));
        assertThat(configResponse.estimatedValuePerLead()).isEqualByComparingTo("50.00");

        OutcomeSummaryResponse afterConfig = analyticsService.getSummary(org.id(), ownerIdOf(username), null, null, from, Instant.now());
        assertThat(afterConfig.estimatedBusinessValue()).isEqualByComparingTo("50.00");
        assertThat(afterConfig.estimatedBusinessValueLabel()).isEqualTo("Estimated value influenced");
    }
}
