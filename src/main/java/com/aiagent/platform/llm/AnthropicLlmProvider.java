package com.aiagent.platform.llm;

import com.aiagent.platform.common.web.CorrelationIdFilter;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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
 * Real Anthropic (Claude) Messages API integration. Uses Spring's {@link RestClient} (already
 * used elsewhere in this codebase -- see {@code OpenAiEmbeddingProvider} -- no new HTTP client
 * dependency), with an explicit connect/read timeout so a hung provider can never hang a chat
 * request indefinitely.
 *
 * <p>The API key is read from the {@code ANTHROPIC_API_KEY} environment variable (never from
 * {@code application.yaml}, never logged, never exposed via any response) -- see {@link
 * #apiKey}. It is intentionally NOT required at application startup (unlike the JWT secret/DB
 * credentials on the {@code prod} profile): an organization may configure every agent to use
 * OpenAI instead, exactly like {@code OPENAI_API_KEY} is not required to start the app either
 * (see {@code OpenAiEmbeddingProvider}). Instead, {@link #complete} fails fast -- immediately,
 * before making any network call -- the first time it is actually invoked with no key
 * configured, which is the earliest point this can be known to matter.
 *
 * <p>Base URL and timeouts are configurable via {@code app.llm.anthropic.*} (see
 * application.yaml) so a self-hosted proxy or different latency profile never requires a code
 * change.
 *
 * <p><strong>Testing:</strong> the package-private {@link #AnthropicLlmProvider(String,
 * RestClient, ObjectMapper)} constructor accepts an already-built {@link RestClient} (e.g. one
 * bound to {@code MockRestServiceServer}), bypassing this class's own base-URL/timeout wiring
 * entirely -- real HTTP behavior (request shape, response parsing, error handling) is exercised
 * against a mock server, never the real Anthropic API, in every automated test.
 */
@Component
public class AnthropicLlmProvider implements LlmProvider {

    private static final Logger log = LoggerFactory.getLogger(AnthropicLlmProvider.class);

    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String MESSAGES_PATH = "/v1/messages";

    /** Deliberately private and never exposed via any getter, log statement, or API response. */
    private final String apiKey;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public AnthropicLlmProvider(
            @Value("${ANTHROPIC_API_KEY:}") String apiKey,
            @Value("${app.llm.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
            @Value("${app.llm.anthropic.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.llm.anthropic.read-timeout-seconds:60}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(apiKey, buildRestClient(baseUrl, connectTimeoutSeconds, readTimeoutSeconds), objectMapper);
    }

    /** Test seam -- see the class Javadoc. Package-private so only this package's tests can bypass real wiring. */
    AnthropicLlmProvider(String apiKey, RestClient restClient, ObjectMapper objectMapper) {
        this.apiKey = apiKey;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /** Package-visible so tests can build a real (non-mocked) client pointed at a local test server/unreachable address for connection-failure/timeout coverage. */
    static RestClient buildRestClient(String baseUrl, long connectTimeoutSeconds, long readTimeoutSeconds) {
        HttpClient httpClient =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    @Override
    public LlmProviderType getProviderType() {
        return LlmProviderType.ANTHROPIC;
    }

    @Override
    public LlmCompletionResponse complete(LlmCompletionRequest request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmProviderException(LlmProviderType.ANTHROPIC, "ANTHROPIC_API_KEY is not configured");
        }

        long startNanos = System.nanoTime();
        log.info(
                "Calling Anthropic model={} requestId={}",
                request.model(),
                MDC.get(CorrelationIdFilter.MDC_KEY));

        String responseBody;
        try {
            responseBody = restClient
                    .post()
                    .uri(MESSAGES_PATH)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", ANTHROPIC_VERSION)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(buildRequestBody(request))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException ex) {
            throw handleErrorResponse(ex, startNanos);
        } catch (ResourceAccessException ex) {
            throw handleConnectivityFailure(ex, startNanos);
        } catch (RestClientException ex) {
            logFailure("request failed", startNanos, null);
            throw new LlmProviderException(LlmProviderType.ANTHROPIC, "Anthropic request failed", ex);
        }

        LlmCompletionResponse response = parseSuccessResponse(responseBody);
        logSuccess(response, startNanos);
        return response;
    }

    private Map<String, Object> buildRequestBody(LlmCompletionRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("max_tokens", request.maxOutputTokens());
        body.put("temperature", request.temperature());
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            body.put("system", request.systemPrompt());
        }
        body.put("messages", request.messages().stream().map(this::toAnthropicMessage).toList());
        if (!request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(this::toAnthropicTool).toList());
        }
        return body;
    }

    private Map<String, Object> toAnthropicTool(ToolDefinition definition) {
        return Map.of("name", definition.name(), "description", definition.description(), "input_schema", definition.inputSchema());
    }

    /**
     * Maps one normalized {@link LlmMessage} to Anthropic's wire shape. A USER turn is a plain
     * string-content message; an ASSISTANT turn carrying tool calls becomes {@code tool_use}
     * content blocks (Anthropic requires the assistant's own prior tool-call message to be
     * replayed verbatim in every subsequent request in the same turn); a TOOL turn (this
     * platform's tool result) becomes a {@code user}-role message with a {@code tool_result}
     * content block, per Anthropic's protocol -- there is no dedicated "tool" role on this API.
     */
    private Map<String, Object> toAnthropicMessage(LlmMessage message) {
        return switch (message.role()) {
            case USER -> Map.of("role", "user", "content", message.content());
            case ASSISTANT -> message.hasToolCalls()
                    ? Map.of("role", "assistant", "content", message.toolCalls().stream().map(this::toAnthropicToolUseBlock).toList())
                    : Map.of("role", "assistant", "content", message.content());
            case TOOL -> Map.of("role", "user", "content", List.of(toAnthropicToolResultBlock(message.toolResult())));
        };
    }

    private Map<String, Object> toAnthropicToolUseBlock(ToolCall call) {
        JsonNode input;
        try {
            input = objectMapper.readTree(call.argumentsJson());
        } catch (RuntimeException ex) {
            input = objectMapper.createObjectNode();
        }
        return Map.of("type", "tool_use", "id", call.id(), "name", call.toolName(), "input", input);
    }

    private Map<String, Object> toAnthropicToolResultBlock(ToolResult result) {
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("type", "tool_result");
        block.put("tool_use_id", result.toolCallId());
        block.put("content", result.success() ? result.resultJson() : ("Error: " + result.errorMessage()));
        if (!result.success()) {
            block.put("is_error", true);
        }
        return block;
    }

    /**
     * Never lets a malformed/unexpected 200 response reach the caller as an unchecked exception
     * (which would surface to the client as a generic 500 instead of the clean 502 every other
     * provider failure gets) -- any parsing problem is wrapped as the same {@link
     * LlmProviderException} every other failure mode throws.
     */
    private LlmCompletionResponse parseSuccessResponse(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String model = textOrNull(root, "model");
            JsonNode usageNode = root.get("usage");
            if (model == null || usageNode == null) {
                throw new LlmProviderException(LlmProviderType.ANTHROPIC, "Anthropic returned an unexpected response shape");
            }

            List<AnthropicMessageResponse.ContentBlock> textBlocks = new ArrayList<>();
            List<ToolCall> toolCalls = new ArrayList<>();
            JsonNode contentNode = root.get("content");
            if (contentNode != null && contentNode.isArray()) {
                for (JsonNode block : contentNode) {
                    if ("tool_use".equals(textOrNull(block, "type"))) {
                        toolCalls.add(parseAnthropicToolUse(block));
                    } else {
                        textBlocks.add(new AnthropicMessageResponse.ContentBlock(textOrNull(block, "type"), textOrEmpty(block, "text")));
                    }
                }
            }

            AnthropicMessageResponse.Usage usage = new AnthropicMessageResponse.Usage(
                    usageNode.path("input_tokens").asInt(0), usageNode.path("output_tokens").asInt(0));
            LlmCompletionResponse normalized = normalize(new AnthropicMessageResponse(model, textBlocks, usage));
            if (toolCalls.isEmpty()) {
                return normalized;
            }
            return new LlmCompletionResponse(
                    normalized.text(),
                    normalized.provider(),
                    normalized.model(),
                    normalized.inputTokens(),
                    normalized.outputTokens(),
                    normalized.totalTokens(),
                    normalized.metadata(),
                    toolCalls);
        } catch (LlmProviderException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new LlmProviderException(LlmProviderType.ANTHROPIC, "Unable to parse Anthropic response", ex);
        }
    }

    /** A {@code tool_use} block's {@code input} is a nested JSON object on the wire -- re-serialized to a string so {@link ToolCall#argumentsJson} has one uniform shape regardless of provider. */
    private ToolCall parseAnthropicToolUse(JsonNode block) {
        JsonNode input = block.get("input");
        String argumentsJson = input == null ? "{}" : objectMapper.writeValueAsString(input);
        return new ToolCall(textOrNull(block, "id"), textOrNull(block, "name"), argumentsJson);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private String textOrEmpty(JsonNode node, String field) {
        String value = textOrNull(node, field);
        return value == null ? "" : value;
    }

    /**
     * Classifies a non-2xx response into a safe, generic-but-specific-enough-to-be-useful log
     * message -- never the raw response body (which could contain provider-side account/billing
     * details) and never any request header. The client-facing message is unaffected either way:
     * {@code GlobalExceptionHandler} maps every {@link LlmProviderException} to the same flat 502
     * regardless of this message's content.
     */
    private LlmProviderException handleErrorResponse(RestClientResponseException ex, long startNanos) {
        int status = ex.getStatusCode().value();
        String classification;
        if (status == 401 || status == 403) {
            classification = "authentication failed";
        } else if (status == 429) {
            classification = "rate limited";
        } else if (status >= 500) {
            classification = "provider server error";
        } else {
            classification = "invalid request";
        }
        logFailure(classification, startNanos, status);
        return new LlmProviderException(
                LlmProviderType.ANTHROPIC, "Anthropic request failed (" + classification + ")", ex);
    }

    private LlmProviderException handleConnectivityFailure(ResourceAccessException ex, long startNanos) {
        String classification = isTimeout(ex.getCause()) ? "timed out" : "connection failed";
        logFailure(classification, startNanos, null);
        return new LlmProviderException(LlmProviderType.ANTHROPIC, "Anthropic request " + classification, ex);
    }

    private void logSuccess(LlmCompletionResponse response, long startNanos) {
        log.info(
                "Anthropic completion succeeded model={} inputTokens={} outputTokens={} latencyMs={} requestId={}",
                response.model(),
                response.inputTokens(),
                response.outputTokens(),
                latencyMs(startNanos),
                MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    private void logFailure(String classification, long startNanos, Integer status) {
        log.warn(
                "Anthropic completion failed reason={} status={} latencyMs={} requestId={}",
                classification,
                status,
                latencyMs(startNanos),
                MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    private long latencyMs(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }

    /** The JDK HttpClient-backed request factory surfaces a read timeout as {@link java.net.http.HttpTimeoutException}, not {@link java.net.SocketTimeoutException} -- both are treated as a timeout here. */
    private boolean isTimeout(Throwable cause) {
        return cause instanceof java.net.SocketTimeoutException || cause instanceof java.net.http.HttpTimeoutException;
    }

    /** Package-visible so the mapping can be unit-tested directly. */
    LlmCompletionResponse normalize(AnthropicMessageResponse raw) {
        String text = raw.content().isEmpty() ? "" : raw.content().get(0).text();
        AnthropicMessageResponse.Usage usage = raw.usage();
        int totalTokens = usage.inputTokens() + usage.outputTokens();
        return new LlmCompletionResponse(
                text, LlmProviderType.ANTHROPIC, raw.model(), usage.inputTokens(), usage.outputTokens(), totalTokens, Map.of());
    }

    /** Minimal, hand-modeled shape of an Anthropic Messages API response -- built manually from the raw JSON tree in {@link #parseSuccessResponse}, sidestepping the need for a snake_case Jackson naming strategy for this one response shape. */
    record AnthropicMessageResponse(String model, List<ContentBlock> content, Usage usage) {
        record ContentBlock(String type, String text) {
        }

        record Usage(int inputTokens, int outputTokens) {
        }
    }
}
