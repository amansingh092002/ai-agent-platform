package com.aiagent.platform.voice;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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
 * All real HTTP traffic to Twilio's Voice REST API lives here and nowhere else -- mirrors {@code
 * WhatsAppApiClient}/{@code GoogleCalendarApiClient}'s established HTTP-provider pattern exactly:
 * {@link RestClient} + {@link JdkClientHttpRequestFactory}, credentials read directly via {@link
 * Value} (never routed through {@code application.yaml}'s fail-at-startup section), and a
 * package-private test constructor accepting a pre-built {@link RestClient} for {@code
 * MockRestServiceServer}-based tests -- no automated test ever calls a real Twilio endpoint.
 *
 * <p>{@code accountSid}/{@code authToken} are platform-level credentials (ONE Twilio account
 * operates every organization's assigned number -- see {@code OrganizationVoiceConnection}'s
 * Javadoc for why there is no per-organization credential here), not required for the application
 * to start on any profile; every method fails fast with {@link VoiceNotConfiguredException} the
 * first time it is actually invoked with either unset.
 */
@Component
public class TwilioApiClient {

    private static final Logger log = LoggerFactory.getLogger(TwilioApiClient.class);
    private static final String API_VERSION_PATH = "/2010-04-01/Accounts/";

    private final String accountSid;
    private final String authToken;
    private final RestClient apiRestClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public TwilioApiClient(
            @Value("${TWILIO_ACCOUNT_SID:}") String accountSid,
            @Value("${TWILIO_AUTH_TOKEN:}") String authToken,
            @Value("${app.voice.api-base-url:https://api.twilio.com}") String apiBaseUrl,
            @Value("${app.voice.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.voice.read-timeout-seconds:15}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(accountSid, authToken, buildRestClient(apiBaseUrl, connectTimeoutSeconds, readTimeoutSeconds), objectMapper);
    }

    /** Test seam -- see the class Javadoc. Package-private so only this package's tests can bypass real wiring. */
    TwilioApiClient(String accountSid, String authToken, RestClient apiRestClient, ObjectMapper objectMapper) {
        this.accountSid = accountSid;
        this.authToken = authToken;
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
        return notBlank(accountSid) && notBlank(authToken);
    }

    /** Exposed so {@code TwilioSignatureValidator} can verify inbound webhooks against the same configured auth token without a second env-var read. */
    public String authTokenOrThrow() {
        requireConfigured();
        return authToken;
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new VoiceNotConfiguredException("Voice integration is not configured");
        }
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    /** Initiates a new outbound call; {@code answerWebhookUrl} is the TwiML this call executes once answered. Returns Twilio's own {@code CallSid}. */
    public String initiateOutboundCall(String toPhone, String fromPhone, String answerWebhookUrl, String statusCallbackUrl) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", toPhone);
        form.add("From", fromPhone);
        form.add("Url", answerWebhookUrl);
        form.add("StatusCallback", statusCallbackUrl);
        form.add("StatusCallbackMethod", "POST");
        form.add("StatusCallbackEvent", "initiated");
        form.add("StatusCallbackEvent", "ringing");
        form.add("StatusCallbackEvent", "answered");
        form.add("StatusCallbackEvent", "completed");
        String operation = "initiate outbound call";
        String responseBody = execute(operation, () -> apiRestClient
                .post()
                .uri(API_VERSION_PATH + "{accountSid}/Calls.json", accountSid)
                .headers(this::authorize)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String callSid = textOrNull(root, "sid");
            if (callSid == null) {
                throw malformed(operation);
            }
            return callSid;
        } catch (VoiceIntegrationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    /** Hangs up a live call immediately. */
    public void endCall(String callSid) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("Status", "completed");
        execute("end call", () -> apiRestClient
                .post()
                .uri(API_VERSION_PATH + "{accountSid}/Calls/{callSid}.json", accountSid, callSid)
                .headers(this::authorize)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
    }

    /** Redirects a live call to new TwiML (used for human-transfer -- see {@code TransferToHumanTool}). */
    public void redirectCall(String callSid, String twiml) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("Twiml", twiml);
        execute("redirect call", () -> apiRestClient
                .post()
                .uri(API_VERSION_PATH + "{accountSid}/Calls/{callSid}.json", accountSid, callSid)
                .headers(this::authorize)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(String.class));
    }

    /** Verifies {@code phoneNumber} genuinely belongs to the platform's own Twilio account before {@code VoiceOnboardingService} ever persists a connection for it -- never trusts a number an organization admin merely typed into a form. */
    public boolean isOwnedPhoneNumber(String phoneNumber) {
        requireConfigured();
        String operation = "verify phone number ownership";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(builder -> builder
                        .path(API_VERSION_PATH + "{accountSid}/IncomingPhoneNumbers.json")
                        .queryParam("PhoneNumber", phoneNumber)
                        .build(accountSid))
                .headers(this::authorize)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode numbers = root.get("incoming_phone_numbers");
            return numbers != null && numbers.isArray() && !numbers.isEmpty();
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    public String getCallStatus(String callSid) {
        requireConfigured();
        String operation = "get call status";
        String responseBody = execute(operation, () -> apiRestClient
                .get()
                .uri(API_VERSION_PATH + "{accountSid}/Calls/{callSid}.json", accountSid, callSid)
                .headers(this::authorize)
                .retrieve()
                .body(String.class));
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return textOrNull(root, "status");
        } catch (RuntimeException ex) {
            throw malformed(operation);
        }
    }

    private void authorize(HttpHeaders headers) {
        String credentials = accountSid + ":" + authToken;
        headers.set(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private VoiceIntegrationException malformed(String operation) {
        return new VoiceIntegrationException(VoiceIntegrationException.Category.MALFORMED_RESPONSE, "Twilio returned an unexpected response");
    }

    private String execute(String operation, java.util.function.Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(operation, ex);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(operation, ex);
        } catch (RestClientException ex) {
            log.warn("Twilio {} failed requestId={}", operation, MDC.get(CorrelationIdFilter.MDC_KEY));
            throw new VoiceIntegrationException(VoiceIntegrationException.Category.UNKNOWN, "Voice provider request failed", ex);
        }
    }

    private VoiceIntegrationException handleErrorResponse(String operation, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        VoiceIntegrationException.Category category;
        String safeMessage;
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN) {
            category = VoiceIntegrationException.Category.AUTHORIZATION_FAILED;
            safeMessage = "Voice provider authorization failed";
        } else if (status == HttpURLConnection.HTTP_NOT_FOUND) {
            category = VoiceIntegrationException.Category.NOT_FOUND;
            safeMessage = "The requested call was not found";
        } else if (status == 429) {
            category = VoiceIntegrationException.Category.RATE_LIMITED;
            safeMessage = "Voice provider is temporarily rate-limiting this request";
        } else if (status >= 500) {
            category = VoiceIntegrationException.Category.PROVIDER_UNAVAILABLE;
            safeMessage = "Voice provider is temporarily unavailable";
        } else {
            category = VoiceIntegrationException.Category.UNKNOWN;
            safeMessage = "Voice provider rejected the request";
        }
        log.warn("Twilio {} failed status={} requestId={}", operation, status, MDC.get(CorrelationIdFilter.MDC_KEY));
        return new VoiceIntegrationException(category, safeMessage, ex);
    }

    private VoiceIntegrationException handleConnectivityFailure(String operation, ResourceAccessException ex) {
        boolean timeout = isTimeout(ex.getCause());
        log.warn("Twilio {} {} requestId={}", operation, timeout ? "timed out" : "connection failed", MDC.get(CorrelationIdFilter.MDC_KEY));
        return new VoiceIntegrationException(
                timeout ? VoiceIntegrationException.Category.TIMEOUT : VoiceIntegrationException.Category.PROVIDER_UNAVAILABLE,
                timeout ? "Voice provider request timed out" : "Could not reach voice provider",
                ex);
    }

    private boolean isTimeout(Throwable cause) {
        return cause instanceof SocketTimeoutException || cause instanceof HttpTimeoutException;
    }
}
