package com.aiagent.platform.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.analytics.dto.CostAnalyticsResponse;
import com.aiagent.platform.analytics.dto.FunnelResponse;
import com.aiagent.platform.analytics.dto.OutcomeSummaryResponse;
import com.aiagent.platform.analytics.dto.OutcomeValueConfigResponse;
import com.aiagent.platform.analytics.dto.UpdateOutcomeValueConfigRequest;
import com.aiagent.platform.appointment.AppointmentConfig;
import com.aiagent.platform.appointment.AppointmentService;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import java.math.BigDecimal;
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
 * Full end-to-end coverage of the REAL {@code /api/organizations/{id}/analytics/**} REST surface
 * -- registers a real user, creates a real organization/agent/conversation, drives real business
 * outcomes through {@code LeadService}/{@code AppointmentService} (the exact same trusted
 * transitions a live tool call would trigger), then reads them back through the actual HTTP JSON
 * API (never by calling the service layer directly, unlike {@code OutcomeAggregationTest}/{@code
 * OutcomeAttributionTest}).
 *
 * <p>Deliberately NOT {@code @Transactional} -- see {@code OutcomeAggregationTest}'s Javadoc for
 * why ({@link OutcomeEventService}'s {@code REQUIRES_NEW} writes are immune to test rollback, and
 * a same-transaction cleanup {@code DELETE} would itself be rolled back). Cleaned up explicitly;
 * organization deletion cascades to {@code outcome_events}/{@code
 * organization_outcome_value_config} (V29 migration).
 */
@SpringBootTest(properties = {
        "app.rate-limit.register.max-requests=1000",
        "app.rate-limit.login.max-requests=1000",
})
@AutoConfigureMockMvc
class OutcomeAnalyticsApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private LeadService leadService;

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private com.aiagent.platform.auth.UserRepository userRepository;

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
        agent.setName("API Agent");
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
    void theFullOutcomeAnalyticsSurfaceReflectsRealBusinessOutcomesThroughTheRealApi() throws Exception {
        String username = "analyticsapi" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Analytics API Org");
        Agent agent = createAgent(org.id());
        Conversation conversation = createConversation(org.id(), agent.getId(), ConversationChannel.WEB);

        LeadCaptureOutcome leadOutcome = leadService.captureLead(
                org.id(), agent.getId(), conversation.getId(), "API Lead", "apilead@example.com", null, null, null, null);
        appointmentService.bookAppointment(
                org.id(), agent.getId(), conversation.getId(), "API Customer", "apicustomer@example.com", null, nextValidBookingSlot(), "UTC",
                AppointmentConfig.defaults());

        MvcResult summaryResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        OutcomeSummaryResponse summary = objectMapper.readValue(summaryResult.getResponse().getContentAsString(), OutcomeSummaryResponse.class);
        assertThat(summary.totalConversations()).isEqualTo(1);
        assertThat(summary.leadsCreated()).isEqualTo(1);
        assertThat(summary.appointmentsBooked()).isEqualTo(1);

        MvcResult funnelResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/funnel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        FunnelResponse funnel = objectMapper.readValue(funnelResult.getResponse().getContentAsString(), FunnelResponse.class);
        assertThat(funnel.leadsCreated()).isEqualTo(1);
        assertThat(funnel.appointmentsBooked()).isEqualTo(1);

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/channels")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        MvcResult costResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/cost")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        CostAnalyticsResponse cost = objectMapper.readValue(costResult.getResponse().getContentAsString(), CostAnalyticsResponse.class);
        assertThat(cost.aiCostUsd()).isNull();
        assertThat(cost.costEstimated()).isFalse();

        mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/guardrails")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        MvcResult drillDownResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/outcomes/LEAD_CREATED")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(drillDownResult.getResponse().getContentAsString()).contains(leadOutcome.lead().getId().toString());
    }

    @Test
    void updatingAndReadingBackTheValueConfigWorksThroughTheRealApi() throws Exception {
        String username = "analyticsapivalue" + UUID.randomUUID();
        String token = registerAndLogin(username);
        OrganizationResponse org = createOrganization(token, "Analytics API Value Org");

        MvcResult beforeResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/value-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        OutcomeValueConfigResponse before = objectMapper.readValue(beforeResult.getResponse().getContentAsString(), OutcomeValueConfigResponse.class);
        assertThat(before.estimatedValuePerLead()).isNull();

        mockMvc.perform(put("/api/organizations/" + org.id() + "/analytics/value-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateOutcomeValueConfigRequest("USD", new BigDecimal("25.00"), null, null))))
                .andExpect(status().isOk());

        MvcResult afterResult = mockMvc.perform(get("/api/organizations/" + org.id() + "/analytics/value-config")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        OutcomeValueConfigResponse after = objectMapper.readValue(afterResult.getResponse().getContentAsString(), OutcomeValueConfigResponse.class);
        assertThat(after.estimatedValuePerLead()).isEqualByComparingTo("25.00");
    }
}
