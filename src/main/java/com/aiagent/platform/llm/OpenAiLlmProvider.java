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
 * Real OpenAI Chat Completions API integration. Mirrors {@link AnthropicLlmProvider} exactly --
 * same {@link RestClient}-based approach, same timeout/error-handling shape, same
 * JsonNode-based response parsing feeding an unchanged {@link #normalize} mapping -- since the
 * {@link LlmProvider} abstraction already made a second real provider a small, symmetric
 * addition rather than a redesign.
 *
 * <p>The API key is read from the {@code OPENAI_API_KEY} environment variable (never from
 * {@code application.yaml}, never logged, never exposed via any response). Not required at
 * application startup -- see {@link AnthropicLlmProvider}'s Javadoc for why -- {@link #complete}
 * fails fast the first time it is actually invoked with no key configured.
 */
@Component
public class OpenAiLlmProvider implements LlmProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiLlmProvider.class);

    private static final String CHAT_COMPLETIONS_PATH = "/v1/chat/completions";

    /** Deliberately private and never exposed via any getter, log statement, or API response. */
    private final String apiKey;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public OpenAiLlmProvider(
            @Value("${OPENAI_API_KEY:}") String apiKey,
            @Value("${app.llm.openai.base-url:https://api.openai.com}") String baseUrl,
            @Value("${app.llm.openai.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            @Value("${app.llm.openai.read-timeout-seconds:60}") long readTimeoutSeconds,
            ObjectMapper objectMapper) {
        this(apiKey, buildRestClient(baseUrl, connectTimeoutSeconds, readTimeoutSeconds), objectMapper);
    }

    /** Test seam -- see {@link AnthropicLlmProvider}'s equivalent constructor. */
    OpenAiLlmProvider(String apiKey, RestClient restClient, ObjectMapper objectMapper) {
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
        return LlmProviderType.OPENAI;
    }

    @Override
    public LlmCompletionResponse complete(LlmCompletionRequest request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmProviderException(LlmProviderType.OPENAI, "OPENAI_API_KEY is not configured");
        }

        long startNanos = System.nanoTime();
        log.info("Calling OpenAI model={} requestId={}", request.model(), MDC.get(CorrelationIdFilter.MDC_KEY));

        String responseBody;
        try {
            responseBody = restClient
                    .post()
                    .uri(CHAT_COMPLETIONS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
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
            throw new LlmProviderException(LlmProviderType.OPENAI, "OpenAI request failed", ex);
        }

        LlmCompletionResponse response = parseSuccessResponse(responseBody);
        logSuccess(response, startNanos);
        return response;
    }

    private Map<String, Object> buildRequestBody(LlmCompletionRequest request) {
        List<Object> messages = new ArrayList<>();
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            messages.add(Map.of("role", "system", "content", request.systemPrompt()));
        }
        request.messages().forEach(m -> messages.add(toOpenAiMessage(m)));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("messages", messages);
        body.put("temperature", request.temperature());
        body.put("max_tokens", request.maxOutputTokens());
        if (!request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(this::toOpenAiTool).toList());
        }
        return body;
    }

    private Map<String, Object> toOpenAiTool(ToolDefinition definition) {
        return Map.of(
                "type", "function",
                "function", Map.of("name", definition.name(), "description", definition.description(), "parameters", definition.inputSchema()));
    }

    /**
     * Maps one normalized {@link LlmMessage} to OpenAI's wire shape. An ASSISTANT turn carrying
     * tool calls becomes a message with a {@code tool_calls} array and {@code content: null}
     * (OpenAI requires the assistant's own prior tool-call message to be replayed verbatim in
     * every subsequent request in the same turn); a TOOL turn (this platform's tool result)
     * becomes a dedicated {@code role: "tool"} message carrying {@code tool_call_id}, per
     * OpenAI's protocol. Built with a mutable map (not {@code Map.of}, which rejects null values)
     * since {@code content: null} is part of the real wire shape for a tool-call message.
     */
    private Object toOpenAiMessage(LlmMessage message) {
        return switch (message.role()) {
            case USER -> Map.of("role", "user", "content", message.content());
            case ASSISTANT -> message.hasToolCalls() ? assistantToolCallMessage(message.toolCalls())
                    : Map.of("role", "assistant", "content", message.content());
            case TOOL -> {
                ToolResult result = message.toolResult();
                yield Map.of(
                        "role", "tool",
                        "tool_call_id", result.toolCallId(),
                        "content", result.success() ? result.resultJson() : ("Error: " + result.errorMessage()));
            }
        };
    }

    private Map<String, Object> assistantToolCallMessage(List<ToolCall> toolCalls) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", null);
        message.put(
                "tool_calls",
                toolCalls.stream()
                        .map(call -> Map.of(
                                "id", call.id(),
                                "type", "function",
                                "function", Map.of("name", call.toolName(), "arguments", call.argumentsJson())))
                        .toList());
        return message;
    }

    private LlmCompletionResponse parseSuccessResponse(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String model = textOrNull(root, "model");
            JsonNode usageNode = root.get("usage");
            JsonNode choicesNode = root.get("choices");
            if (model == null || usageNode == null || choicesNode == null || !choicesNode.isArray()) {
                throw new LlmProviderException(LlmProviderType.OPENAI, "OpenAI returned an unexpected response shape");
            }

            List<OpenAiChatCompletionResponse.Choice> choices = new ArrayList<>();
            List<ToolCall> toolCalls = new ArrayList<>();
            for (JsonNode choiceNode : choicesNode) {
                JsonNode messageNode = choiceNode.get("message");
                String role = messageNode == null ? null : textOrNull(messageNode, "role");
                String content = messageNode == null ? "" : textOrEmpty(messageNode, "content");
                choices.add(new OpenAiChatCompletionResponse.Choice(new OpenAiChatCompletionResponse.Message(role, content)));

                JsonNode toolCallsNode = messageNode == null ? null : messageNode.get("tool_calls");
                if (toolCallsNode != null && toolCallsNode.isArray()) {
                    for (JsonNode toolCallNode : toolCallsNode) {
                        toolCalls.add(parseOpenAiToolCall(toolCallNode));
                    }
                }
            }

            OpenAiChatCompletionResponse.Usage usage = new OpenAiChatCompletionResponse.Usage(
                    usageNode.path("prompt_tokens").asInt(0),
                    usageNode.path("completion_tokens").asInt(0),
                    usageNode.path("total_tokens").asInt(0));
            LlmCompletionResponse normalized = normalize(new OpenAiChatCompletionResponse(model, choices, usage));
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
            throw new LlmProviderException(LlmProviderType.OPENAI, "Unable to parse OpenAI response", ex);
        }
    }

    /** Unlike Anthropic's nested {@code input} object, OpenAI's {@code function.arguments} is already a JSON-encoded string on the wire -- used as {@link ToolCall#argumentsJson} verbatim. */
    private ToolCall parseOpenAiToolCall(JsonNode toolCallNode) {
        JsonNode function = toolCallNode.get("function");
        String name = function == null ? null : textOrNull(function, "name");
        String argumentsJson = function == null ? "{}" : textOrEmpty(function, "arguments");
        return new ToolCall(textOrNull(toolCallNode, "id"), name, argumentsJson);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private String textOrEmpty(JsonNode node, String field) {
        String value = textOrNull(node, field);
        return value == null ? "" : value;
    }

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
        return new LlmProviderException(LlmProviderType.OPENAI, "OpenAI request failed (" + classification + ")", ex);
    }

    private LlmProviderException handleConnectivityFailure(ResourceAccessException ex, long startNanos) {
        String classification = isTimeout(ex.getCause()) ? "timed out" : "connection failed";
        logFailure(classification, startNanos, null);
        return new LlmProviderException(LlmProviderType.OPENAI, "OpenAI request " + classification, ex);
    }

    private void logSuccess(LlmCompletionResponse response, long startNanos) {
        log.info(
                "OpenAI completion succeeded model={} inputTokens={} outputTokens={} latencyMs={} requestId={}",
                response.model(),
                response.inputTokens(),
                response.outputTokens(),
                latencyMs(startNanos),
                MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    private void logFailure(String classification, long startNanos, Integer status) {
        log.warn(
                "OpenAI completion failed reason={} status={} latencyMs={} requestId={}",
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
    LlmCompletionResponse normalize(OpenAiChatCompletionResponse raw) {
        String text = raw.choices().isEmpty() ? "" : raw.choices().get(0).message().content();
        OpenAiChatCompletionResponse.Usage usage = raw.usage();
        return new LlmCompletionResponse(
                text,
                LlmProviderType.OPENAI,
                raw.model(),
                usage.promptTokens(),
                usage.completionTokens(),
                usage.totalTokens(),
                Map.of());
    }

    /** Minimal, hand-modeled shape of an OpenAI Chat Completions response -- built manually from the raw JSON tree in {@link #parseSuccessResponse}. */
    record OpenAiChatCompletionResponse(String model, List<Choice> choices, Usage usage) {
        record Choice(Message message) {
        }

        record Message(String role, String content) {
        }

        record Usage(int promptTokens, int completionTokens, int totalTokens) {
        }
    }
}
