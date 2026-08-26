package com.aiagent.platform.instagram;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
 * All real HTTP traffic to Meta's Instagram OAuth/Graph APIs (authorization URL construction,
 * token exchange, identity verification, outbound messages) lives here and nowhere else -- {@link
 * InstagramOAuthService}/{@link MetaInstagramProvider} only ever talk to this client, never to
 * Meta's REST shapes directly. Mirrors {@code GoogleCalendarApiClient}'s classic-OAuth pattern
 * combined with {@code WhatsAppApiClient}'s outbound-messaging/error-classification pattern:
 * {@link RestClient} + {@link JdkClientHttpRequestFactory}, credentials read directly via {@link
 * Value} (never routed through {@code application.yaml}'s fail-at-startup section), and a
 * package-private test constructor accepting pre-built {@link RestClient}s for {@code
 * MockRestServiceServer}-based tests -- no automated test ever calls a real Meta endpoint.
 *
 * <p><strong>Meta API decision (documented assumption -- verify before production use):</strong>
 * this targets "Instagram API with Instagram Login" (the newer product that authorizes directly
 * against an Instagram professional account, without requiring a linked Facebook Page), using a
 * classic OAuth 2.0 authorization-code redirect: {@code /oauth/authorize} -> exchange the
 * returned {@code code} at {@code api.instagram.com/oauth/access_token} for a short-lived token,
 * then this client's {@link #exchangeCodeForToken} additionally upgrades it to a long-lived token
 * via {@code graph.instagram.com/access_token} (Meta's documented long-lived-token exchange).
 * Sending/receiving messages and reading identity use {@code graph.instagram.com}. Endpoint paths
 * and required scopes ({@code app.instagram.oauth-scopes}, default {@code
 * instagram_business_basic,instagram_business_manage_messages}) reflect this phase's best-effort
 * reading of Meta's documentation and have NOT been verified against a live Meta app -- see the
 * README's "Meta one-time setup" section for what the platform owner must confirm/adjust before
 * go-live. If Meta's actual current requirements differ, only this class's URLs/field names need
 * to change -- no caller depends on Meta's specific shapes.
 *
 * <p>{@code appId}/{@code appSecret}/{@code redirectUri} are not required for the application to
 * start on any profile; every method here fails fast with {@link InstagramNotConfiguredException}
 * the first time it is actually invoked with any of them unset.
 */
@Component
public class InstagramApiClient {

    private static final Logger log = LoggerFactory.getLogger(InstagramApiClient.class);

    private final String appId;
    private final String appSecret;
    private final String redirectUri;
    private final String scopes;
    private final String authBaseUrl;
    private final RestClient tokenRestClient;
    private final RestClient apiRestClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public InstagramApiClient(
            @Value("${META_INSTAGRAM_APP_ID:}") String appId,
            @Value("${META_INSTAGRAM_APP_SECRET:}") String appSecret,
            @Value("${META_INSTAGRAM_REDIRECT_URI:}") String redirectUri,
            @Value("${app.instagram.oauth-scopes:instagram_business_basic,instagram_business_manage_messages}") String scopes,
            @Value("${app.instagram.auth-base-url:https://www.instagram.com/oauth/authorize}") String authBaseUrl,
            @Value("${app.instagram.token-base-url:https://api.instagram.com}") String tokenBaseUrl,
            @Value("${app.instagram.api-base-url:https://graph.instagram.com/v21.0}") String apiBaseUrl,
            @Value("${app.instagram.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.instagram.read-timeout-seconds:15}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(
                appId,
                appSecret,
                redirectUri,
                scopes,
                authBaseUrl,
                buildRestClient(tokenBaseUrl, connectTimeoutSeconds, readTimeoutSeconds),
                buildRestClient(apiBaseUrl, connectTimeoutSeconds, readTimeoutSeconds),
                objectMapper);
    }

    /** Test seam -- see the class Javadoc. Package-private so only this package's tests can bypass real wiring. */
    InstagramApiClient(
            String appId,
            String appSecret,
            String redirectUri,
            String scopes,
            String authBaseUrl,
            RestClient tokenRestClient,
            RestClient apiRestClient,
            ObjectMapper objectMapper) {
        this.appId = appId;
        this.appSecret = appSecret;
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
        return notBlank(appId) && notBlank(appSecret) && notBlank(redirectUri);
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new InstagramNotConfiguredException("Instagram integration is not configured");
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** {@code state} must already be a persisted, unpredictable {@code OAuthState} id -- this method does no state management itself, see {@link InstagramOAuthService}. */
    public String buildAuthorizationUrl(String state) {
        requireConfigured();
        return authBaseUrl
                + "?client_id=" + encode(appId)
                + "&redirect_uri=" + encode(redirectUri)
                + "&response_type=code"
                + "&scope=" + encode(scopes)
                + "&state=" + encode(state);
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Exchanges the authorization {@code code} for a short-lived token, then immediately upgrades it to a long-lived one -- both real HTTP calls happen here so every caller only ever sees the final, usable long-lived token. */
    public InstagramTokenResponse exchangeCodeForToken(String code) {
        requireConfigured();
        String shortLivedToken = exchangeShortLivedToken(code);
        return exchangeLongLivedToken(shortLivedToken);
    }

    private String exchangeShortLivedToken(String code) {
        String operation = "exchange authorization code";
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", appId);
        form.add("client_secret", appSecret);
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        String responseBody = execute(operation, () -> tokenRestClient
                .post()
                .uri("/oauth/access_token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String accessToken = textOrNull(root, "access_token");
            if (accessToken == null) {
                throw malformed(operation);
            }
            return accessToken;
        } catch (InstagramIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    private InstagramTokenResponse exchangeLongLivedToken(String shortLivedToken) {
        String operation = "exchange long-lived token";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(builder -> builder
                        .path("/access_token")
                        .queryParam("grant_type", "ig_exchange_token")
                        .queryParam("client_secret", appSecret)
                        .queryParam("access_token", shortLivedToken)
                        .build())
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String accessToken = textOrNull(root, "access_token");
            if (accessToken == null) {
                throw malformed(operation);
            }
            return new InstagramTokenResponse(accessToken);
        } catch (InstagramIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    /** Also serves as verification that {@code accessToken} genuinely grants access to an Instagram professional account -- a failure here (401/403) means the token is not usable, and must not be trusted. */
    public InstagramIdentityInfo fetchIdentity(String accessToken) {
        String operation = "fetch Instagram identity";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(builder -> builder
                        .path("/me")
                        .queryParam("fields", "user_id,username,name")
                        .queryParam("access_token", accessToken)
                        .build())
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String businessAccountId = textOrNull(root, "user_id");
            if (businessAccountId == null) {
                throw malformed(operation);
            }
            return new InstagramIdentityInfo(businessAccountId, textOrNull(root, "username"), textOrNull(root, "name"));
        } catch (InstagramIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public String sendTextMessage(String accessToken, String instagramBusinessAccountId, String recipientId, String text) {
        String operation = "send text message";
        Map<String, Object> body = Map.of(
                "recipient", Map.of("id", recipientId),
                "message", Map.of("text", text));
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri(builder -> builder.path("/{igId}/messages").queryParam("access_token", accessToken).build(instagramBusinessAccountId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return textOrNull(root, "message_id");
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private InstagramIntegrationException malformed(String operation) {
        return new InstagramIntegrationException(InstagramIntegrationException.Category.MALFORMED_RESPONSE, "Instagram returned an unexpected response");
    }

    /** Every real HTTP call in this class funnels through here so error classification is applied uniformly -- mirrors {@code WhatsAppApiClient#execute}/{@code GoogleCalendarApiClient#execute}. */
    private String execute(String operation, java.util.function.Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(operation, ex);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(operation, ex);
        } catch (RestClientException ex) {
            log.warn("Instagram {} failed requestId={}", operation, MDC.get(CorrelationIdFilter.MDC_KEY));
            throw new InstagramIntegrationException(InstagramIntegrationException.Category.UNKNOWN, "Instagram request failed", ex);
        }
    }

    private InstagramIntegrationException handleErrorResponse(String operation, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        InstagramIntegrationException.Category category;
        String safeMessage;
        if (status == 401 || status == 403) {
            category = InstagramIntegrationException.Category.AUTHORIZATION_FAILED;
            safeMessage = "Instagram authorization failed";
        } else if (status == 404) {
            category = InstagramIntegrationException.Category.NOT_FOUND;
            safeMessage = "The requested Instagram resource was not found";
        } else if (status == 429) {
            category = InstagramIntegrationException.Category.RATE_LIMITED;
            safeMessage = "Instagram is temporarily rate-limiting this request";
        } else if (status >= 500) {
            category = InstagramIntegrationException.Category.PROVIDER_UNAVAILABLE;
            safeMessage = "Instagram is temporarily unavailable";
        } else {
            category = InstagramIntegrationException.Category.UNKNOWN;
            safeMessage = "Instagram rejected the request";
        }
        log.warn("Instagram {} failed status={} requestId={}", operation, status, MDC.get(CorrelationIdFilter.MDC_KEY));
        return new InstagramIntegrationException(category, safeMessage, ex);
    }

    private InstagramIntegrationException handleConnectivityFailure(String operation, ResourceAccessException ex) {
        boolean timeout = isTimeout(ex.getCause());
        log.warn("Instagram {} {} requestId={}", operation, timeout ? "timed out" : "connection failed", MDC.get(CorrelationIdFilter.MDC_KEY));
        return new InstagramIntegrationException(
                timeout ? InstagramIntegrationException.Category.TIMEOUT : InstagramIntegrationException.Category.PROVIDER_UNAVAILABLE,
                timeout ? "Instagram request timed out" : "Could not reach Instagram",
                ex);
    }

    private boolean isTimeout(Throwable cause) {
        return cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException;
    }
}
