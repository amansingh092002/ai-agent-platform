package com.aiagent.platform.whatsapp;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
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
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * All real HTTP traffic to Meta's Graph API (Embedded Signup token exchange, phone number
 * lookup, outbound messages) lives here and nowhere else -- {@link MetaWhatsAppProvider} and
 * {@link WhatsAppConnectionService} only ever talk to this client, never to Meta's REST shapes
 * directly. Mirrors {@code GoogleCalendarApiClient}/{@code HubSpotApiClient}'s established HTTP-
 * provider pattern: {@link RestClient} + {@link JdkClientHttpRequestFactory}, credentials read
 * directly via {@link Value} (never routed through {@code application.yaml}'s fail-at-startup
 * section), and a package-private test constructor accepting a pre-built {@link RestClient} for
 * {@code MockRestServiceServer}-based tests -- no automated test ever calls a real Meta endpoint.
 *
 * <p>{@code appId}/{@code appSecret} are not required for the application to start on any
 * profile; every method here fails fast with {@link WhatsAppNotConfiguredException} the first
 * time it is actually invoked with any of them unset, matching {@code
 * GoogleCalendarApiClient}'s "fail at first use, not at boot" convention.
 */
@Component
public class WhatsAppApiClient {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppApiClient.class);

    private final String appId;
    private final String appSecret;
    private final RestClient apiRestClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public WhatsAppApiClient(
            @Value("${META_WHATSAPP_APP_ID:}") String appId,
            @Value("${META_WHATSAPP_APP_SECRET:}") String appSecret,
            @Value("${app.whatsapp.api-base-url:https://graph.facebook.com/v20.0}") String apiBaseUrl,
            @Value("${app.whatsapp.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.whatsapp.read-timeout-seconds:15}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(appId, appSecret, buildRestClient(apiBaseUrl, connectTimeoutSeconds, readTimeoutSeconds), objectMapper);
    }

    /** Test seam -- see the class Javadoc. Package-private so only this package's tests can bypass real wiring. */
    WhatsAppApiClient(String appId, String appSecret, RestClient apiRestClient, ObjectMapper objectMapper) {
        this.appId = appId;
        this.appSecret = appSecret;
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
        return notBlank(appId) && notBlank(appSecret);
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new WhatsAppNotConfiguredException("WhatsApp integration is not configured");
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** Exchanges an Embedded Signup {@code code} (delivered to the authenticated dashboard via Meta's JS SDK popup, never via a public redirect callback -- see {@code WhatsAppConnectionService}'s Javadoc) for a long-lived System User access token. */
    public WhatsAppTokenResponse exchangeCodeForToken(String code) {
        requireConfigured();
        String operation = "exchange embedded signup code";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(builder -> builder
                        .path("/oauth/access_token")
                        .queryParam("client_id", appId)
                        .queryParam("client_secret", appSecret)
                        .queryParam("code", code)
                        .build())
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String accessToken = textOrNull(root, "access_token");
            if (accessToken == null) {
                throw malformed(operation);
            }
            return new WhatsAppTokenResponse(accessToken);
        } catch (WhatsAppIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    /** Also serves as verification that {@code accessToken} genuinely grants access to {@code phoneNumberId} -- a failure here (401/403) means the caller-supplied id does not belong to the token that was just exchanged, and must not be trusted. */
    public WhatsAppPhoneNumberInfo fetchPhoneNumberInfo(String accessToken, String phoneNumberId) {
        String operation = "fetch phone number info";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(builder -> builder
                        .path("/{phoneNumberId}")
                        .queryParam("fields", "display_phone_number,verified_name")
                        .build(phoneNumberId))
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return new WhatsAppPhoneNumberInfo(textOrNull(root, "display_phone_number"), textOrNull(root, "verified_name"));
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public String sendTextMessage(String accessToken, String phoneNumberId, String toPhone, String text) {
        String operation = "send text message";
        Map<String, Object> body = Map.of(
                "messaging_product", "whatsapp",
                "to", toPhone,
                "type", "text",
                "text", Map.of("body", text));
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri("/{phoneNumberId}/messages", phoneNumberId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode messages = root.get("messages");
            if (messages != null && messages.isArray() && !messages.isEmpty()) {
                return textOrNull(messages.get(0), "id");
            }
            return null;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public void markMessageRead(String accessToken, String phoneNumberId, String providerMessageId) {
        String operation = "mark message read";
        Map<String, Object> body = Map.of(
                "messaging_product", "whatsapp",
                "status", "read",
                "message_id", providerMessageId);
        execute(operation, () -> apiRestClient
                .post()
                .uri("/{phoneNumberId}/messages", phoneNumberId)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private WhatsAppIntegrationException malformed(String operation) {
        return new WhatsAppIntegrationException(WhatsAppIntegrationException.Category.MALFORMED_RESPONSE, "WhatsApp returned an unexpected response");
    }

    /** Every real HTTP call in this class funnels through here so error classification is applied uniformly -- mirrors {@code GoogleCalendarApiClient#execute}. */
    private String execute(String operation, java.util.function.Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(operation, ex);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(operation, ex);
        } catch (RestClientException ex) {
            log.warn("WhatsApp {} failed requestId={}", operation, MDC.get(CorrelationIdFilter.MDC_KEY));
            throw new WhatsAppIntegrationException(WhatsAppIntegrationException.Category.UNKNOWN, "WhatsApp request failed", ex);
        }
    }

    private WhatsAppIntegrationException handleErrorResponse(String operation, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        WhatsAppIntegrationException.Category category;
        String safeMessage;
        if (status == 401 || status == 403) {
            category = WhatsAppIntegrationException.Category.AUTHORIZATION_FAILED;
            safeMessage = "WhatsApp authorization failed";
        } else if (status == 404) {
            category = WhatsAppIntegrationException.Category.NOT_FOUND;
            safeMessage = "The requested WhatsApp resource was not found";
        } else if (status == 429) {
            category = WhatsAppIntegrationException.Category.RATE_LIMITED;
            safeMessage = "WhatsApp is temporarily rate-limiting this request";
        } else if (status >= 500) {
            category = WhatsAppIntegrationException.Category.PROVIDER_UNAVAILABLE;
            safeMessage = "WhatsApp is temporarily unavailable";
        } else {
            category = WhatsAppIntegrationException.Category.UNKNOWN;
            safeMessage = "WhatsApp rejected the request";
        }
        log.warn("WhatsApp {} failed status={} requestId={}", operation, status, MDC.get(CorrelationIdFilter.MDC_KEY));
        return new WhatsAppIntegrationException(category, safeMessage, ex);
    }

    private WhatsAppIntegrationException handleConnectivityFailure(String operation, ResourceAccessException ex) {
        boolean timeout = isTimeout(ex.getCause());
        log.warn("WhatsApp {} {} requestId={}", operation, timeout ? "timed out" : "connection failed", MDC.get(CorrelationIdFilter.MDC_KEY));
        return new WhatsAppIntegrationException(
                timeout ? WhatsAppIntegrationException.Category.TIMEOUT : WhatsAppIntegrationException.Category.PROVIDER_UNAVAILABLE,
                timeout ? "WhatsApp request timed out" : "Could not reach WhatsApp",
                ex);
    }

    private boolean isTimeout(Throwable cause) {
        return cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException;
    }
}
