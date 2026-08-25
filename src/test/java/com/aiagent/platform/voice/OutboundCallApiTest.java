package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.voice.dto.CallNowRequest;
import com.aiagent.platform.voice.dto.ConnectVoiceRequest;
import com.aiagent.platform.voice.dto.OutboundCallScheduleResponse;
import com.aiagent.platform.voice.dto.ScheduleOutboundCallRequest;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Minimal outbound-calling dashboard API -- "Call Now" and "Schedule Call" -- see the phase's explicit "do not build a campaign manager" requirement. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundCallApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private TwilioApiClient apiClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DoNotCallEntryRepository doNotCallEntryRepository;

    @AfterEach
    void cleanUp() {
        TestTransaction.end();
        jdbcTemplate.update("DELETE FROM rate_limit_counters WHERE rate_limit_key LIKE 'register:%' OR rate_limit_key LIKE 'login:%'");
    }

    private String registerAndLogin(String username) throws Exception {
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

    private OrganizationResponse createOrganization(String token, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/organizations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateOrganizationRequest(name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), OrganizationResponse.class);
    }

    private AgentResponse createAgent(String token, UUID organizationId, String name) throws Exception {
        CreateAgentRequest request = new CreateAgentRequest(name, "d", "You are helpful.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0.7, 500);
        MvcResult result = mockMvc.perform(post("/api/organizations/" + organizationId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), AgentResponse.class);
    }

    private record Fixture(String ownerToken, OrganizationResponse org, AgentResponse agent) {
    }

    private Fixture setUpConnected(String slug) throws Exception {
        String ownerToken = registerAndLogin("outbound" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Outbound Org " + slug);
        AgentResponse agent = createAgent(ownerToken, org.id(), "Outbound Agent " + slug);
        when(apiClient.isOwnedPhoneNumber(anyString())).thenReturn(true);
        String phoneNumber = "+1555" + String.format("%07d", Math.abs(UUID.randomUUID().hashCode()) % 10_000_000);
        mockMvc.perform(post("/api/organizations/" + org.id() + "/voice/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ConnectVoiceRequest(phoneNumber))))
                .andExpect(status().isNoContent());
        return new Fixture(ownerToken, org, agent);
    }

    @Test
    void schedulingACallPersistsAScheduledRow() throws Exception {
        Fixture fx = setUpConnected("schedule");
        ScheduleOutboundCallRequest request = new ScheduleOutboundCallRequest(
                fx.agent().id(), "+15551234567", "Jane Doe", OutboundCallPurpose.FOLLOW_UP, LocalDateTime.now().plusHours(1), "UTC", null, null);

        MvcResult result = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/outbound/schedule")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        OutboundCallScheduleResponse response = objectMapper.readValue(result.getResponse().getContentAsString(), OutboundCallScheduleResponse.class);

        assertThat(response.status()).isEqualTo(OutboundCallScheduleStatus.SCHEDULED);
        assertThat(response.purpose()).isEqualTo(OutboundCallPurpose.FOLLOW_UP);
    }

    @Test
    void callingAnAgentFromAnotherOrganizationIsRejected() throws Exception {
        Fixture fx = setUpConnected("crossagent");
        Fixture otherOrg = setUpConnected("crossagentother");

        CallNowRequest request = new CallNowRequest(otherOrg.agent().id(), "+15551234567", null, OutboundCallPurpose.MANUAL);
        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/outbound/call-now")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void callingANumberOnTheDoNotCallListStillCreatesTheScheduleRecordButNeverPlacesTheCall() throws Exception {
        Fixture fx = setUpConnected("dnc");
        doNotCallEntryRepository.insertIfAbsent(fx.org().id(), "+15559990000", "test opt-out");

        mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/outbound/call-now")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CallNowRequest(fx.agent().id(), "+15559990000", null, OutboundCallPurpose.MANUAL))))
                .andExpect(status().isCreated());

        // "Call Now" schedules-then-immediately-attempts in one step -- OutboundCallPolicyService
        // rejects the actual attempt (see OutboundCallPolicyServiceTest), which OutboundCallService
        // safely converts into a FAILED schedule rather than ever calling Twilio to place the call.
        org.mockito.Mockito.verify(apiClient, org.mockito.Mockito.never())
                .initiateOutboundCall(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void cancelingAScheduledCallMarksItCanceled() throws Exception {
        Fixture fx = setUpConnected("cancel");
        ScheduleOutboundCallRequest request = new ScheduleOutboundCallRequest(
                fx.agent().id(), "+15551234567", null, OutboundCallPurpose.REMINDER, LocalDateTime.now().plusDays(1), "UTC", null, null);
        MvcResult scheduled = mockMvc.perform(post("/api/organizations/" + fx.org().id() + "/voice/outbound/schedule")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn();
        OutboundCallScheduleResponse created = objectMapper.readValue(scheduled.getResponse().getContentAsString(), OutboundCallScheduleResponse.class);

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/voice/outbound/" + created.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult list = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/voice/outbound")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(list.getResponse().getContentAsString()).contains("\"status\":\"CANCELED\"");
    }
}
