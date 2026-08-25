package com.aiagent.platform.calendar;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * All real HTTP traffic to Google (OAuth token endpoint + Calendar/userinfo APIs) lives here and
 * nowhere else -- every other class in this application (including {@code
 * GoogleCalendarBookingProvider}, which implements the provider-agnostic {@code BookingProvider})
 * only ever talks to this client, never to Google's REST shapes directly. Mirrors {@code
 * AnthropicLlmProvider}'s established HTTP-provider pattern: {@link RestClient} +
 * {@link JdkClientHttpRequestFactory}, credentials read directly via {@link Value} (never routed
 * through {@code application.yaml}'s fail-at-startup section), and a package-private test
 * constructor accepting pre-built {@link RestClient}s for {@code MockRestServiceServer}-based
 * tests -- no automated test ever calls a real Google endpoint.
 *
 * <p>{@link #GOOGLE_CLIENT_ID}/{@link #clientSecret}/{@code redirectUri} are not required for the
 * application to start on any profile; every method here fails fast with {@link
 * GoogleCalendarNotConfiguredException} the first time it is actually invoked with any of them
 * unset, matching {@code AnthropicLlmProvider}'s "fail at first use, not at boot" convention.
 */
@Component
public class GoogleCalendarApiClient {

    private static final Logger log = LoggerFactory.getLogger(GoogleCalendarApiClient.class);

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String scopes;
    private final String authBaseUrl;
    private final RestClient tokenRestClient;
    private final RestClient apiRestClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public GoogleCalendarApiClient(
            @Value("${GOOGLE_CLIENT_ID:}") String clientId,
            @Value("${GOOGLE_CLIENT_SECRET:}") String clientSecret,
            @Value("${GOOGLE_REDIRECT_URI:}") String redirectUri,
            @Value("${GOOGLE_OAUTH_SCOPES:https://www.googleapis.com/auth/calendar}") String scopes,
            @Value("${app.calendar.google.auth-base-url:https://accounts.google.com/o/oauth2/v2/auth}") String authBaseUrl,
            @Value("${app.calendar.google.token-base-url:https://oauth2.googleapis.com}") String tokenBaseUrl,
            @Value("${app.calendar.google.api-base-url:https://www.googleapis.com}") String apiBaseUrl,
            @Value("${app.calendar.google.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.calendar.google.read-timeout-seconds:15}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(
                clientId,
                clientSecret,
                redirectUri,
                scopes,
                authBaseUrl,
                buildRestClient(tokenBaseUrl, connectTimeoutSeconds, readTimeoutSeconds),
                buildRestClient(apiBaseUrl, connectTimeoutSeconds, readTimeoutSeconds),
                objectMapper);
    }

    /** Test seam -- see the class Javadoc. Package-private so only this package's tests can bypass real wiring. */
    GoogleCalendarApiClient(
            String clientId,
            String clientSecret,
            String redirectUri,
            String scopes,
            String authBaseUrl,
            RestClient tokenRestClient,
            RestClient apiRestClient,
            ObjectMapper objectMapper) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.scopes = scopes;
        this.authBaseUrl = authBaseUrl;
        this.tokenRestClient = tokenRestClient;
        this.apiRestClient = apiRestClient;
        this.objectMapper = objectMapper;
    }

    static RestClient buildRestClient(String baseUrl, long connectTimeoutSeconds, long readTimeoutSeconds) {
        HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public boolean isConfigured() {
        return notBlank(clientId) && notBlank(clientSecret) && notBlank(redirectUri);
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new GoogleCalendarNotConfiguredException();
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** {@code state} must already be a persisted, unpredictable {@link OAuthState#getId()} -- this method does no state management itself, see {@code GoogleOAuthService}. */
    public String buildAuthorizationUrl(String state) {
        requireConfigured();
        return authBaseUrl
                + "?client_id=" + encode(clientId)
                + "&redirect_uri=" + encode(redirectUri)
                + "&response_type=code"
                + "&access_type=offline"
                + "&prompt=consent"
                + "&scope=" + encode(scopes)
                + "&state=" + encode(state);
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public GoogleTokenResponse exchangeCodeForToken(String code) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", code);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        return postToken(form, "token exchange");
    }

    public GoogleTokenResponse refreshAccessToken(String refreshToken) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("refresh_token", refreshToken);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("grant_type", "refresh_token");
        return postToken(form, "token refresh");
    }

    private GoogleTokenResponse postToken(MultiValueMap<String, String> form, String operation) {
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> tokenRestClient
                .post()
                .uri("/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String accessToken = textOrNull(root, "access_token");
            if (accessToken == null) {
                throw malformed(operation);
            }
            String refreshTokenValue = textOrNull(root, "refresh_token");
            long expiresInSeconds = root.path("expires_in").asLong(3600);
            String scope = textOrNull(root, "scope");
            return new GoogleTokenResponse(accessToken, refreshTokenValue, Instant.now().plusSeconds(expiresInSeconds), scope);
        } catch (GoogleCalendarIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public GoogleUserInfo fetchUserInfo(String accessToken) {
        String operation = "fetch user info";
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri("/oauth2/v2/userinfo")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return new GoogleUserInfo(textOrNull(root, "email"));
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public List<GoogleCalendarListEntry> listCalendars(String accessToken) {
        String operation = "list calendars";
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri("/calendar/v3/users/me/calendarList")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            List<GoogleCalendarListEntry> entries = new ArrayList<>();
            JsonNode items = root.get("items");
            if (items != null && items.isArray()) {
                for (JsonNode item : items) {
                    entries.add(new GoogleCalendarListEntry(
                            textOrNull(item, "id"),
                            textOrNull(item, "summary"),
                            textOrNull(item, "timeZone"),
                            item.path("primary").asBoolean(false)));
                }
            }
            return entries;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public List<GoogleBusyInterval> queryFreeBusy(String accessToken, String calendarId, Instant timeMin, Instant timeMax) {
        String operation = "query free/busy";
        Map<String, Object> body = Map.of(
                "timeMin", timeMin.toString(),
                "timeMax", timeMax.toString(),
                "items", List.of(Map.of("id", calendarId)));
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri("/calendar/v3/freeBusy")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode calendarNode = root.path("calendars").path(calendarId);
            List<GoogleBusyInterval> busy = new ArrayList<>();
            JsonNode busyArray = calendarNode.get("busy");
            if (busyArray != null && busyArray.isArray()) {
                for (JsonNode interval : busyArray) {
                    String start = textOrNull(interval, "start");
                    String end = textOrNull(interval, "end");
                    if (start != null && end != null) {
                        busy.add(new GoogleBusyInterval(Instant.parse(start), Instant.parse(end)));
                    }
                }
            }
            return busy;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public GoogleEventCreationResult insertEvent(String accessToken, String calendarId, GoogleCalendarEventRequest request) {
        String operation = "create calendar event";
        Map<String, Object> body = buildEventBody(request);
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri("/calendar/v3/calendars/{calendarId}/events", calendarId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String eventId = textOrNull(root, "id");
            String status = textOrNull(root, "status");
            if (eventId == null) {
                throw malformed(operation);
            }
            return new GoogleEventCreationResult(eventId, status);
        } catch (GoogleCalendarIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    private Map<String, Object> buildEventBody(GoogleCalendarEventRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("summary", request.title());
        if (request.description() != null && !request.description().isBlank()) {
            body.put("description", request.description());
        }
        body.put("start", Map.of("dateTime", request.startTime().toString(), "timeZone", request.timezone()));
        body.put("end", Map.of("dateTime", request.endTime().toString(), "timeZone", request.timezone()));
        if (request.attendeeEmail() != null && !request.attendeeEmail().isBlank()) {
            body.put("attendees", List.of(Map.of("email", request.attendeeEmail())));
        }
        return body;
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private GoogleCalendarIntegrationException malformed(String operation) {
        return new GoogleCalendarIntegrationException(
                GoogleCalendarIntegrationException.Category.MALFORMED_RESPONSE,
                "Google Calendar returned an unexpected response");
    }

    /**
     * Every real HTTP call in this class funnels through here so error classification (never the
     * raw response body/headers, which could contain account-identifying or billing detail) is
     * applied uniformly -- mirrors {@code AnthropicLlmProvider}'s {@code handleErrorResponse}/
     * {@code handleConnectivityFailure} split.
     */
    private String execute(String operation, java.util.function.Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(operation, ex);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(operation, ex);
        } catch (RestClientException ex) {
            log.warn("Google Calendar {} failed requestId={}", operation, MDC.get(CorrelationIdFilter.MDC_KEY));
            throw new GoogleCalendarIntegrationException(
                    GoogleCalendarIntegrationException.Category.UNKNOWN, "Google Calendar request failed", ex);
        }
    }

    private GoogleCalendarIntegrationException handleErrorResponse(String operation, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        GoogleCalendarIntegrationException.Category category;
        String safeMessage;
        if (status == 401 || status == 403) {
            category = GoogleCalendarIntegrationException.Category.AUTHORIZATION_FAILED;
            safeMessage = "Google Calendar authorization failed";
        } else if (status == 404) {
            category = GoogleCalendarIntegrationException.Category.CALENDAR_NOT_FOUND;
            safeMessage = "The requested calendar was not found";
        } else if (status == 429) {
            category = GoogleCalendarIntegrationException.Category.RATE_LIMITED;
            safeMessage = "Google Calendar is temporarily rate-limiting this request";
        } else if (status >= 500) {
            category = GoogleCalendarIntegrationException.Category.PROVIDER_UNAVAILABLE;
            safeMessage = "Google Calendar is temporarily unavailable";
        } else {
            category = GoogleCalendarIntegrationException.Category.UNKNOWN;
            safeMessage = "Google Calendar rejected the request";
        }
        log.warn("Google Calendar {} failed status={} requestId={}", operation, status, MDC.get(CorrelationIdFilter.MDC_KEY));
        return new GoogleCalendarIntegrationException(category, safeMessage, ex);
    }

    private GoogleCalendarIntegrationException handleConnectivityFailure(String operation, ResourceAccessException ex) {
        boolean timeout = isTimeout(ex.getCause());
        log.warn(
                "Google Calendar {} {} requestId={}",
                operation,
                timeout ? "timed out" : "connection failed",
                MDC.get(CorrelationIdFilter.MDC_KEY));
        return new GoogleCalendarIntegrationException(
                timeout ? GoogleCalendarIntegrationException.Category.TIMEOUT : GoogleCalendarIntegrationException.Category.PROVIDER_UNAVAILABLE,
                timeout ? "Google Calendar request timed out" : "Could not reach Google Calendar",
                ex);
    }

    private boolean isTimeout(Throwable cause) {
        return cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException;
    }

    private void logSuccess(String operation, long startNanos) {
        log.info(
                "Google Calendar {} succeeded latencyMs={} requestId={}",
                operation,
                Duration.ofNanos(System.nanoTime() - startNanos).toMillis(),
                MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}
