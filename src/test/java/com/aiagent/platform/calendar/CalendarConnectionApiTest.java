package com.aiagent.platform.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aiagent.platform.agent.dto.AgentResponse;
import com.aiagent.platform.agent.dto.CreateAgentRequest;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.auth.dto.AuthTokenResponse;
import com.aiagent.platform.auth.dto.LoginRequest;
import com.aiagent.platform.auth.dto.RegisterRequest;
import com.aiagent.platform.calendar.dto.CalendarConnectionResponse;
import com.aiagent.platform.calendar.dto.ConnectGoogleCalendarResponse;
import com.aiagent.platform.calendar.dto.GoogleCalendarListItemResponse;
import com.aiagent.platform.calendar.dto.SelectCalendarRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.dto.AddMemberRequest;
import com.aiagent.platform.organization.dto.CreateOrganizationRequest;
import com.aiagent.platform.organization.dto.OrganizationResponse;
import com.aiagent.platform.rbac.RoleRepository;
import java.time.Instant;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.type.TypeFactory;

/**
 * Full HTTP-level coverage of the Google Calendar integration surface -- real Spring context,
 * real Postgres, real RBAC (via {@code OrganizationMembershipService}), {@link
 * GoogleCalendarApiClient} mocked so no automated test ever calls Google. Covers authorization
 * (OWNER allowed, MEMBER denied, cross-tenant forged organization id denied), the OAuth callback
 * end to end (including that it redirects rather than returning bare JSON), server-side
 * calendar-accessibility verification, and that no response body ever carries a token.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "APP_CALENDAR_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class CalendarConnectionApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @MockitoBean
    private GoogleCalendarApiClient apiClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * This class registers a real user in nearly every test -- {@code rate_limit_counters} is a
     * table SHARED across every test class in the same {@code mvn test} run, keyed only by
     * client IP, regardless of which Spring context incremented it (see {@code ApprovalApiTest}'s
     * identical cleanup for the same reason). Without this, a later, unrelated test class still
     * running under the production-safe default register/login limit could see an
     * already-exhausted counter and fail with 429s that have nothing to do with its own behavior.
     *
     * <p>Unlike {@code ApprovalApiTest} (deliberately not {@code @Transactional}), this class IS
     * {@code @Transactional} -- {@code @AfterEach} runs INSIDE that same about-to-be-rolled-back
     * test transaction by default, so a plain {@code jdbcTemplate.update(DELETE ...)} here would
     * itself be rolled back and never actually take effect. {@link TestTransaction#end()} ends
     * (rolls back, same as would happen anyway) the test's own transaction first, so this DELETE
     * runs with no active transaction and genuinely auto-commits.
     */
    @AfterEach
    void cleanUpRateLimitCounters() {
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

    private String addMemberWithRole(String ownerToken, UUID organizationId, String username, String roleName) throws Exception {
        String memberToken = registerAndLogin(username);
        long numericId = userRepository.findByEmail(username + "@example.com").orElseThrow().getNumericId();
        UUID roleId = roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow().getId();
        mockMvc.perform(post("/api/organizations/" + organizationId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AddMemberRequest(numericId, roleId))))
                .andExpect(status().isCreated());
        return memberToken;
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

    private record Fixture(String ownerToken, OrganizationResponse org) {
    }

    private Fixture setUp(String slug) throws Exception {
        String ownerToken = registerAndLogin("calowner" + slug + UUID.randomUUID());
        OrganizationResponse org = createOrganization(ownerToken, "Calendar Org " + slug);
        return new Fixture(ownerToken, org);
    }

    @Test
    void statusIsNotConnectedByDefaultAndReadableByAnyActiveMember() throws Exception {
        Fixture fx = setUp("status");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "calmember" + UUID.randomUUID(), "MEMBER");

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andReturn();
        CalendarConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), CalendarConnectionResponse.class);

        assertThat(response.status()).isEqualTo(CalendarConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void ownerCanInitiateAConnectionAndReceivesAnAuthorizationUrl() throws Exception {
        Fixture fx = setUp("connect");
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar/google/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        ConnectGoogleCalendarResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), ConnectGoogleCalendarResponse.class);

        assertThat(response.authorizationUrl()).contains("state=");
    }

    @Test
    void aMemberWithoutOrganizationManageCannotInitiateAConnection() throws Exception {
        Fixture fx = setUp("connectdenied");
        String memberToken = addMemberWithRole(fx.ownerToken(), fx.org().id(), "calmemberdenied" + UUID.randomUUID(), "MEMBER");

        mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar/google/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + memberToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void aForgedOrganizationIdTheCallerIsNotAMemberOfIsRejected() throws Exception {
        Fixture ownOrg = setUp("forgedowner");
        Fixture otherOrg = setUp("forgedother");

        mockMvc.perform(get("/api/organizations/" + otherOrg.org().id() + "/calendar/google/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownOrg.ownerToken()))
                .andExpect(status().isNotFound());
    }

    @Test
    void theOauthCallbackCompletesTheConnectionAndRedirectsToTheDashboardRatherThanReturningJson() throws Exception {
        Fixture fx = setUp("callback");
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        MvcResult connectResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar/google/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        ConnectGoogleCalendarResponse connectResponse =
                objectMapper.readValue(connectResult.getResponse().getContentAsString(), ConnectGoogleCalendarResponse.class);
        String state = connectResponse.authorizationUrl().substring(connectResponse.authorizationUrl().indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code"))
                .thenReturn(new GoogleTokenResponse("ya29.access", "1//refresh", Instant.now().plusSeconds(3600), "scope"));
        when(apiClient.fetchUserInfo("ya29.access")).thenReturn(new GoogleUserInfo("owner@example.com"));

        MvcResult callbackResult = mockMvc.perform(get("/api/public/integrations/google-calendar/callback")
                        .param("state", state)
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = callbackResult.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).contains("googleCalendar=connected");
        assertThat(location).contains(fx.org().id().toString());
        // Never a bare JSON body carrying anything sensitive for what is fundamentally a browser navigation.
        assertThat(callbackResult.getResponse().getContentAsString()).isBlank();
    }

    @Test
    void aCallbackWithAnUnknownStateRedirectsToAGenericErrorPageRatherThanExposingDetail() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/public/integrations/google-calendar/callback")
                        .param("state", UUID.randomUUID().toString())
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).contains("googleCalendar=error");
    }

    @Test
    void listingCalendarsRequiresOrganizationManageAndReturnsOnlySafeFields() throws Exception {
        Fixture fx = setUp("listcal");
        connectViaCallback(fx);
        when(apiClient.listCalendars("ya29.access")).thenReturn(List.of(
                new GoogleCalendarListEntry("primary", "owner@example.com", "UTC", true)));

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar/google/calendars")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isOk())
                .andReturn();
        List<GoogleCalendarListItemResponse> calendars = objectMapper.readValue(
                result.getResponse().getContentAsString(),
                TypeFactory.createDefaultInstance().constructCollectionType(List.class, GoogleCalendarListItemResponse.class));

        assertThat(calendars).hasSize(1);
        assertThat(calendars.get(0).id()).isEqualTo("primary");
        assertThat(result.getResponse().getContentAsString()).doesNotContainIgnoringCase("token");
    }

    @Test
    void selectingACalendarNotAccessibleThroughTheAccountIsRejected() throws Exception {
        Fixture fx = setUp("selectbad");
        connectViaCallback(fx);
        when(apiClient.listCalendars("ya29.access")).thenReturn(List.of(
                new GoogleCalendarListEntry("primary", "owner@example.com", "UTC", true)));

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/calendar/google/calendar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SelectCalendarRequest("not-my-calendar"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void selectingAnAccessibleCalendarSucceedsAndStatusReflectsIt() throws Exception {
        Fixture fx = setUp("selectgood");
        connectViaCallback(fx);
        when(apiClient.listCalendars("ya29.access")).thenReturn(List.of(
                new GoogleCalendarListEntry("team@group.calendar.google.com", "Team", "America/New_York", false)));

        mockMvc.perform(put("/api/organizations/" + fx.org().id() + "/calendar/google/calendar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SelectCalendarRequest("team@group.calendar.google.com"))))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        CalendarConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), CalendarConnectionResponse.class);
        assertThat(response.selectedCalendarId()).isEqualTo("team@group.calendar.google.com");
    }

    @Test
    void disconnectingClearsTheConnectionAndAllowsReconnecting() throws Exception {
        Fixture fx = setUp("disconnect");
        connectViaCallback(fx);

        mockMvc.perform(delete("/api/organizations/" + fx.org().id() + "/calendar/google")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andExpect(status().isNoContent());

        MvcResult result = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        CalendarConnectionResponse response =
                objectMapper.readValue(result.getResponse().getContentAsString(), CalendarConnectionResponse.class);
        assertThat(response.status()).isEqualTo(CalendarConnectionStatus.DISCONNECTED);
    }

    private void connectViaCallback(Fixture fx) throws Exception {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        MvcResult connectResult = mockMvc.perform(get("/api/organizations/" + fx.org().id() + "/calendar/google/connect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fx.ownerToken()))
                .andReturn();
        ConnectGoogleCalendarResponse connectResponse =
                objectMapper.readValue(connectResult.getResponse().getContentAsString(), ConnectGoogleCalendarResponse.class);
        String state = connectResponse.authorizationUrl().substring(connectResponse.authorizationUrl().indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(anyString()))
                .thenReturn(new GoogleTokenResponse("ya29.access", "1//refresh", Instant.now().plusSeconds(3600), "scope"));
        when(apiClient.fetchUserInfo(anyString())).thenReturn(new GoogleUserInfo("owner@example.com"));
        mockMvc.perform(get("/api/public/integrations/google-calendar/callback")
                        .param("state", state)
                        .param("code", "auth-code"))
                .andExpect(status().is3xxRedirection());
    }
}
