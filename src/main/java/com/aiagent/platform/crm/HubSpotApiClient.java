package com.aiagent.platform.crm;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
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
 * All real HTTP traffic to HubSpot (OAuth token endpoint + Contacts/Notes API) lives here and
 * nowhere else -- mirrors {@code GoogleCalendarApiClient}'s established pattern exactly ({@link
 * RestClient} + {@link JdkClientHttpRequestFactory}, credentials read directly via {@link Value},
 * a package-private test constructor for {@code MockRestServiceServer}-based tests). No automated
 * test ever calls the real HubSpot API.
 *
 * <p>{@code HUBSPOT_CLIENT_ID}/{@code HUBSPOT_CLIENT_SECRET}/{@code HUBSPOT_REDIRECT_URI} are not
 * required for the application to start on any profile; every method here fails fast with {@link
 * CrmNotConfiguredException} the first time it is actually invoked with any of them unset.
 */
@Component
public class HubSpotApiClient {

    private static final Logger log = LoggerFactory.getLogger(HubSpotApiClient.class);

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String scopes;
    private final String authBaseUrl;
    private final RestClient tokenRestClient;
    private final RestClient apiRestClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public HubSpotApiClient(
            @Value("${HUBSPOT_CLIENT_ID:}") String clientId,
            @Value("${HUBSPOT_CLIENT_SECRET:}") String clientSecret,
            @Value("${HUBSPOT_REDIRECT_URI:}") String redirectUri,
            @Value("${HUBSPOT_OAUTH_SCOPES:crm.objects.contacts.read crm.objects.contacts.write}") String scopes,
            @Value("${app.crm.hubspot.auth-base-url:https://app.hubspot.com/oauth/authorize}") String authBaseUrl,
            @Value("${app.crm.hubspot.token-base-url:https://api.hubapi.com}") String tokenBaseUrl,
            @Value("${app.crm.hubspot.api-base-url:https://api.hubapi.com}") String apiBaseUrl,
            @Value("${app.crm.hubspot.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.crm.hubspot.read-timeout-seconds:15}") long readTimeoutSeconds,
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
    HubSpotApiClient(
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
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public boolean isConfigured() {
        return notBlank(clientId) && notBlank(clientSecret) && notBlank(redirectUri);
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new CrmNotConfiguredException();
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    public String buildAuthorizationUrl(String state) {
        requireConfigured();
        return authBaseUrl
                + "?client_id=" + encode(clientId)
                + "&redirect_uri=" + encode(redirectUri)
                + "&scope=" + encode(scopes)
                + "&state=" + encode(state);
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public HubSpotTokenResponse exchangeCodeForToken(String code) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        form.add("redirect_uri", redirectUri);
        return postToken(form, "token exchange");
    }

    public HubSpotTokenResponse refreshAccessToken(String refreshToken) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        form.add("client_id", clientId);
        form.add("client_secret", clientSecret);
        return postToken(form, "token refresh");
    }

    private HubSpotTokenResponse postToken(MultiValueMap<String, String> form, String operation) {
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> tokenRestClient
                .post()
                .uri("/oauth/v1/token")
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
            long expiresInSeconds = root.path("expires_in").asLong(1800);
            return new HubSpotTokenResponse(accessToken, refreshTokenValue, Instant.now().plusSeconds(expiresInSeconds));
        } catch (CrmIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    /** {@code GET /oauth/v1/access-tokens/{token}} -- HubSpot's own token-introspection endpoint, used here purely to show a safe "connected as ___" label; never returns anything sensitive beyond what the connected account already knows about itself. */
    public HubSpotAccountInfo fetchAccountInfo(String accessToken) {
        String operation = "fetch account info";
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri("/oauth/v1/access-tokens/{token}", accessToken)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return new HubSpotAccountInfo(textOrNull(root, "hub_domain"), textOrNull(root, "user"));
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    /** Returns the matching contact's id, or {@code null} if no contact has this email -- never throws NOT_FOUND for a legitimate "no match yet" (that is the normal case on a first sync). */
    public String findContactIdByEmail(String accessToken, String email) {
        String operation = "search contact";
        Map<String, Object> body = Map.of(
                "filterGroups", List.of(Map.of(
                        "filters", List.of(Map.of("propertyName", "email", "operator", "EQ", "value", email)))),
                "limit", 1);
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri("/crm/v3/objects/contacts/search")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode results = root.get("results");
            if (results == null || !results.isArray() || results.isEmpty()) {
                return null;
            }
            return textOrNull(results.get(0), "id");
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public HubSpotContactResult createContact(String accessToken, CrmLeadData leadData) {
        String operation = "create contact";
        Map<String, Object> body = Map.of("properties", contactProperties(leadData));
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri("/crm/v3/objects/contacts")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        return parseContactResult(responseBody, operation);
    }

    public HubSpotContactResult updateContact(String accessToken, String contactId, CrmLeadData leadData) {
        String operation = "update contact";
        Map<String, Object> body = Map.of("properties", contactProperties(leadData));
        long startNanos = System.nanoTime();
        String responseBody = execute(operation, () -> apiRestClient
                .patch()
                .uri("/crm/v3/objects/contacts/{contactId}", contactId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
        return parseContactResult(responseBody, operation);
    }

    /** HubSpot associates a note with a contact in the SAME create call (v3 API) -- one round trip, not two. */
    public void addNoteToContact(String accessToken, String contactId, String note) {
        String operation = "create note";
        Map<String, Object> body = Map.of(
                "properties", Map.of(
                        "hs_note_body", note,
                        "hs_timestamp", Instant.now().toString()),
                "associations", List.of(Map.of(
                        "to", Map.of("id", contactId),
                        "types", List.of(Map.of("associationCategory", "HUBSPOT_DEFINED", "associationTypeId", 202)))));
        long startNanos = System.nanoTime();
        execute(operation, () -> apiRestClient
                .post()
                .uri("/crm/v3/objects/notes")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        logSuccess(operation, startNanos);
    }

    private Map<String, Object> contactProperties(CrmLeadData leadData) {
        Map<String, Object> properties = new LinkedHashMap<>();
        if (leadData.email() != null && !leadData.email().isBlank()) {
            properties.put("email", leadData.email());
        }
        if (leadData.name() != null && !leadData.name().isBlank()) {
            properties.put("firstname", leadData.name());
        }
        if (leadData.phone() != null && !leadData.phone().isBlank()) {
            properties.put("phone", leadData.phone());
        }
        if (leadData.company() != null && !leadData.company().isBlank()) {
            properties.put("company", leadData.company());
        }
        return properties;
    }

    private HubSpotContactResult parseContactResult(String responseBody, String operation) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String id = textOrNull(root, "id");
            if (id == null) {
                throw malformed(operation);
            }
            return new HubSpotContactResult(id);
        } catch (CrmIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private CrmIntegrationException malformed(String operation) {
        return new CrmIntegrationException(CrmIntegrationException.Category.MALFORMED_RESPONSE, "HubSpot returned an unexpected response");
    }

    private String execute(String operation, java.util.function.Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(operation, ex);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(operation, ex);
        } catch (RestClientException ex) {
            log.warn("HubSpot {} failed requestId={}", operation, MDC.get(CorrelationIdFilter.MDC_KEY));
            throw new CrmIntegrationException(CrmIntegrationException.Category.UNKNOWN, "HubSpot request failed", ex);
        }
    }

    private CrmIntegrationException handleErrorResponse(String operation, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        CrmIntegrationException.Category category;
        String safeMessage;
        if (status == 401) {
            category = CrmIntegrationException.Category.AUTHORIZATION_FAILED;
            safeMessage = "CRM authorization failed";
        } else if (status == 403) {
            category = CrmIntegrationException.Category.PERMISSION_DENIED;
            safeMessage = "CRM permission denied";
        } else if (status == 404) {
            category = CrmIntegrationException.Category.NOT_FOUND;
            safeMessage = "The requested CRM record was not found";
        } else if (status == 429) {
            category = CrmIntegrationException.Category.RATE_LIMITED;
            safeMessage = "CRM is temporarily rate-limiting this request";
        } else if (status >= 500) {
            category = CrmIntegrationException.Category.PROVIDER_UNAVAILABLE;
            safeMessage = "CRM is temporarily unavailable";
        } else {
            category = CrmIntegrationException.Category.UNKNOWN;
            safeMessage = "CRM rejected the request";
        }
        log.warn("HubSpot {} failed status={} requestId={}", operation, status, MDC.get(CorrelationIdFilter.MDC_KEY));
        return new CrmIntegrationException(category, safeMessage, ex);
    }

    private CrmIntegrationException handleConnectivityFailure(String operation, ResourceAccessException ex) {
        boolean timeout = isTimeout(ex.getCause());
        log.warn("HubSpot {} {} requestId={}", operation, timeout ? "timed out" : "connection failed", MDC.get(CorrelationIdFilter.MDC_KEY));
        return new CrmIntegrationException(
                timeout ? CrmIntegrationException.Category.TIMEOUT : CrmIntegrationException.Category.PROVIDER_UNAVAILABLE,
                timeout ? "CRM request timed out" : "Could not reach CRM",
                ex);
    }

    private boolean isTimeout(Throwable cause) {
        return cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException;
    }

    private void logSuccess(String operation, long startNanos) {
        log.info("HubSpot {} succeeded latencyMs={} requestId={}", operation, Duration.ofNanos(System.nanoTime() - startNanos).toMillis(), MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}
