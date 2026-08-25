package com.aiagent.platform.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real HTTP-level coverage of {@link GoogleCalendarApiClient}, using {@link MockRestServiceServer}
 * bound to the exact two {@link RestClient}s the client uses internally (see {@code
 * AnthropicLlmProviderTest} for the established pattern this mirrors) -- the real Google API is
 * never called by any automated test.
 */
class GoogleCalendarApiClientTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(GoogleCalendarApiClient client, MockRestServiceServer tokenServer, MockRestServiceServer apiServer) {
    }

    private Fixture client(String clientId, String clientSecret, String redirectUri) {
        RestClient.Builder tokenBuilder = RestClient.builder().baseUrl("https://oauth2.googleapis.com");
        RestClient.Builder apiBuilder = RestClient.builder().baseUrl("https://www.googleapis.com");
        MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(tokenBuilder).build();
        MockRestServiceServer apiServer = MockRestServiceServer.bindTo(apiBuilder).build();
        GoogleCalendarApiClient client = new GoogleCalendarApiClient(
                clientId, clientSecret, redirectUri, "https://www.googleapis.com/auth/calendar",
                "https://accounts.google.com/o/oauth2/v2/auth", tokenBuilder.build(), apiBuilder.build(), objectMapper);
        return new Fixture(client, tokenServer, apiServer);
    }

    private Fixture configuredClient() {
        return client("client-id-123", "client-secret-xyz", "https://app.example.com/callback");
    }

    @Test
    void buildsAWellFormedAuthorizationUrlIncludingTheOpaqueState() {
        GoogleCalendarApiClient client = configuredClient().client();

        String url = client.buildAuthorizationUrl("a-state-value");

        assertThat(url).startsWith("https://accounts.google.com/o/oauth2/v2/auth?");
        assertThat(url).contains("client_id=client-id-123");
        assertThat(url).contains("state=a-state-value");
        assertThat(url).contains("access_type=offline");
        assertThat(url).contains("prompt=consent");
        // The redirect_uri and secret must never be exposed via anything other than this exact,
        // server-controlled URL -- but they are legitimately present in THIS url since Google
        // itself requires them for the authorization request.
        assertThat(url).contains("redirect_uri=");
    }

    @Test
    void failsFastWithNoNetworkCallWhenNotConfigured() {
        GoogleCalendarApiClient unconfigured = client("", "", "").client();

        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.buildAuthorizationUrl("some-state"))
                .isInstanceOf(GoogleCalendarNotConfiguredException.class);
        assertThatThrownBy(() -> unconfigured.exchangeCodeForToken("some-code"))
                .isInstanceOf(GoogleCalendarNotConfiguredException.class);
        assertThatThrownBy(() -> unconfigured.refreshAccessToken("some-refresh-token"))
                .isInstanceOf(GoogleCalendarNotConfiguredException.class);
    }

    @Test
    void exchangesAnAuthorizationCodeForATokenResponse() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://oauth2.googleapis.com/token"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(withSuccess(
                        """
                        {"access_token":"ya29.access","refresh_token":"1//refresh","expires_in":3600,"scope":"https://www.googleapis.com/auth/calendar","token_type":"Bearer"}
                        """,
                        MediaType.APPLICATION_JSON));

        GoogleTokenResponse response = fixture.client().exchangeCodeForToken("auth-code-1");

        assertThat(response.accessToken()).isEqualTo("ya29.access");
        assertThat(response.refreshToken()).isEqualTo("1//refresh");
        assertThat(response.expiresAt()).isAfter(Instant.now());
        fixture.tokenServer().verify();
    }

    @Test
    void refreshOmittingARefreshTokenReturnsNullRefreshTokenNeverAnEmptyOrFabricatedOne() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://oauth2.googleapis.com/token"))
                .andRespond(withSuccess("""
                        {"access_token":"ya29.refreshed","expires_in":3600}
                        """, MediaType.APPLICATION_JSON));

        GoogleTokenResponse response = fixture.client().refreshAccessToken("1//existing-refresh");

        assertThat(response.accessToken()).isEqualTo("ya29.refreshed");
        assertThat(response.refreshToken()).isNull();
    }

    @Test
    void aTokenExchangeAuthFailureIsClassifiedAsAuthorizationFailedNeverExposingTheRawBody() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://oauth2.googleapis.com/token"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .body("{\"error\":\"invalid_grant\",\"error_description\":\"Token has been expired or revoked.\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("bad-code"))
                .isInstanceOf(GoogleCalendarIntegrationException.class)
                .satisfies(ex -> {
                    GoogleCalendarIntegrationException integrationEx = (GoogleCalendarIntegrationException) ex;
                    assertThat(integrationEx.getCategory()).isEqualTo(GoogleCalendarIntegrationException.Category.AUTHORIZATION_FAILED);
                    assertThat(integrationEx.getMessage()).doesNotContain("invalid_grant").doesNotContain("Token has been expired");
                });
    }

    @Test
    void fetchesUserInfoWithABearerToken() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/oauth2/v2/userinfo"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer ya29.access"))
                .andRespond(withSuccess("{\"email\":\"owner@example.com\"}", MediaType.APPLICATION_JSON));

        GoogleUserInfo info = fixture.client().fetchUserInfo("ya29.access");

        assertThat(info.email()).isEqualTo("owner@example.com");
    }

    @Test
    void listsCalendarsMappingOnlyTheSafeFields() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/users/me/calendarList"))
                .andRespond(withSuccess(
                        """
                        {"items":[
                          {"id":"primary","summary":"owner@example.com","timeZone":"America/New_York","primary":true},
                          {"id":"team@group.calendar.google.com","summary":"Team Calendar","timeZone":"UTC","primary":false}
                        ]}
                        """,
                        MediaType.APPLICATION_JSON));

        List<GoogleCalendarListEntry> calendars = fixture.client().listCalendars("ya29.access");

        assertThat(calendars).hasSize(2);
        assertThat(calendars.get(0).id()).isEqualTo("primary");
        assertThat(calendars.get(0).primary()).isTrue();
        assertThat(calendars.get(1).summary()).isEqualTo("Team Calendar");
    }

    @Test
    void queriesFreeBusyAndParsesBusyIntervalsForTheRequestedCalendar() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/freeBusy"))
                .andRespond(withSuccess(
                        """
                        {"calendars":{"primary":{"busy":[
                          {"start":"2027-03-15T10:00:00Z","end":"2027-03-15T10:30:00Z"}
                        ]}}}
                        """,
                        MediaType.APPLICATION_JSON));

        List<GoogleBusyInterval> busy = fixture.client().queryFreeBusy(
                "ya29.access", "primary", Instant.parse("2027-03-15T00:00:00Z"), Instant.parse("2027-03-16T00:00:00Z"));

        assertThat(busy).hasSize(1);
        assertThat(busy.get(0).start()).isEqualTo(Instant.parse("2027-03-15T10:00:00Z"));
    }

    @Test
    void insertsAnEventAndReturnsTheExternalEventId() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/calendars/primary/events"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"evt_abc123\",\"status\":\"confirmed\"}", MediaType.APPLICATION_JSON));

        GoogleCalendarEventRequest request = new GoogleCalendarEventRequest(
                "Appointment: Jane Doe", null, Instant.parse("2027-03-15T10:00:00Z"),
                Instant.parse("2027-03-15T10:30:00Z"), "UTC", "jane@example.com");
        GoogleEventCreationResult result = fixture.client().insertEvent("ya29.access", "primary", request);

        assertThat(result.eventId()).isEqualTo("evt_abc123");
        assertThat(result.status()).isEqualTo("confirmed");
    }

    @Test
    void aRateLimitedResponseIsClassifiedAsRateLimited() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/users/me/calendarList"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().listCalendars("ya29.access"))
                .isInstanceOf(GoogleCalendarIntegrationException.class)
                .satisfies(ex -> assertThat(((GoogleCalendarIntegrationException) ex).getCategory())
                        .isEqualTo(GoogleCalendarIntegrationException.Category.RATE_LIMITED));
    }

    @Test
    void aServerErrorResponseIsClassifiedAsProviderUnavailable() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/users/me/calendarList"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().listCalendars("ya29.access"))
                .isInstanceOf(GoogleCalendarIntegrationException.class)
                .satisfies(ex -> assertThat(((GoogleCalendarIntegrationException) ex).getCategory())
                        .isEqualTo(GoogleCalendarIntegrationException.Category.PROVIDER_UNAVAILABLE));
    }

    @Test
    void aMalformedSuccessResponseIsHandledSafelyRatherThanThrowingAnUncheckedParsingException() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://www.googleapis.com/calendar/v3/users/me/calendarList"))
                .andRespond(withSuccess("not json at all", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().listCalendars("ya29.access"))
                .isInstanceOf(GoogleCalendarIntegrationException.class);
    }
}
