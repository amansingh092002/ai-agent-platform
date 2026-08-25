package com.aiagent.platform.llm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real Anthropic Messages API streaming (Server-Sent Events, {@code "stream": true}) -- the
 * concrete adapter for {@link StreamingLlmProvider}. Uses the JDK's {@link HttpClient} directly
 * (not Spring's {@code RestClient}, which is not designed for incrementally consuming a
 * still-downloading response body).
 *
 * <p>Parses Anthropic's documented SSE event sequence: {@code message_start} (carries {@code
 * usage.input_tokens}), {@code content_block_start} (announces a block's index/type -- a {@code
 * tool_use} block's {@code id}/{@code name} are ONLY ever present here, never in a later delta),
 * {@code content_block_delta} ({@code text_delta} for plain text, {@code input_json_delta} for a
 * tool call's streaming arguments), {@code content_block_stop} (that index's content is complete),
 * {@code message_delta} (carries the final {@code usage.output_tokens}), and {@code message_stop}.
 */
@Component
public class AnthropicStreamingLlmProvider implements StreamingLlmProvider {

    private static final Logger log = LoggerFactory.getLogger(AnthropicStreamingLlmProvider.class);
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final String MESSAGES_PATH = "/v1/messages";

    private final String apiKey;
    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public AnthropicStreamingLlmProvider(
            @Value("${ANTHROPIC_API_KEY:}") String apiKey,
            @Value("${app.llm.anthropic.base-url:https://api.anthropic.com}") String baseUrl,
            @Value("${app.llm.anthropic.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            ObjectMapper objectMapper) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
    }

    @Override
    public LlmProviderType getProviderType() {
        return LlmProviderType.ANTHROPIC;
    }

    @Override
    public StreamingHandle startGeneration(LlmCompletionRequest request, StreamingLlmListener listener) {
        if (apiKey == null || apiKey.isBlank()) {
            listener.onError(new LlmProviderException(LlmProviderType.ANTHROPIC, "ANTHROPIC_API_KEY is not configured"));
            return () -> { };
        }
        StreamRun run = new StreamRun(request, listener);
        Thread worker = Thread.ofVirtual().name("anthropic-stream-" + System.identityHashCode(run)).start(run::execute);
        return () -> {
            run.cancelled.set(true);
            worker.interrupt();
        };
    }

    private Map<String, Object> buildRequestBody(LlmCompletionRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.model());
        body.put("max_tokens", request.maxOutputTokens());
        body.put("temperature", request.temperature());
        body.put("stream", true);
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            body.put("system", request.systemPrompt());
        }
        body.put("messages", request.messages().stream().map(this::toAnthropicMessage).toList());
        if (!request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(t -> Map.of(
                    "name", t.name(), "description", t.description(), "input_schema", t.inputSchema())).toList());
        }
        return body;
    }

    private Map<String, Object> toAnthropicMessage(LlmMessage message) {
        return switch (message.role()) {
            case USER -> Map.of("role", "user", "content", message.content());
            case ASSISTANT -> message.hasToolCalls()
                    ? Map.of("role", "assistant", "content", message.toolCalls().stream().map(this::toAnthropicToolUseBlock).toList())
                    : Map.of("role", "assistant", "content", message.content());
            case TOOL -> Map.of("role", "user", "content", List.of(Map.of(
                    "type", "tool_result",
                    "tool_use_id", message.toolResult().toolCallId(),
                    "content", message.toolResult().success() ? message.toolResult().resultJson() : "Error: " + message.toolResult().errorMessage())));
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

    /** Parses one SSE {@code data:} JSON payload for the given {@code event} name -- package-visible and side-effect-free so it can be unit-tested directly against literal SSE payloads, without opening any real connection. */
    static ParsedEvent parseEvent(String eventName, String dataJson, ObjectMapper objectMapper) {
        try {
            JsonNode data = objectMapper.readTree(dataJson);
            return switch (eventName) {
                case "message_start" -> new ParsedEvent(
                        ParsedEvent.Kind.MESSAGE_START, 0, null, null, null, null, data.path("message").path("usage").path("input_tokens").asInt(0), 0);
                case "content_block_start" -> parseContentBlockStart(data);
                case "content_block_delta" -> parseContentBlockDelta(data);
                case "content_block_stop" -> new ParsedEvent(ParsedEvent.Kind.BLOCK_STOP, data.path("index").asInt(0), null, null, null, null, 0, 0);
                case "message_delta" -> new ParsedEvent(
                        ParsedEvent.Kind.MESSAGE_DELTA, 0, null, null, null, null, 0, data.path("usage").path("output_tokens").asInt(0));
                case "message_stop" -> new ParsedEvent(ParsedEvent.Kind.MESSAGE_STOP, 0, null, null, null, null, 0, 0);
                default -> null;
            };
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static ParsedEvent parseContentBlockStart(JsonNode data) {
        int index = data.path("index").asInt(0);
        JsonNode block = data.get("content_block");
        if (block == null || !"tool_use".equals(block.path("type").asString(""))) {
            return null; // a text block's start carries nothing this application needs
        }
        return new ParsedEvent(
                ParsedEvent.Kind.TOOL_CALL_START, index, block.path("id").asString(null), block.path("name").asString(null), null, null, 0, 0);
    }

    private static ParsedEvent parseContentBlockDelta(JsonNode data) {
        int index = data.path("index").asInt(0);
        JsonNode delta = data.get("delta");
        if (delta == null) {
            return null;
        }
        String type = delta.path("type").asString("");
        if ("text_delta".equals(type)) {
            return new ParsedEvent(ParsedEvent.Kind.TEXT_DELTA, index, null, null, delta.path("text").asString(""), null, 0, 0);
        }
        if ("input_json_delta".equals(type)) {
            return new ParsedEvent(ParsedEvent.Kind.TOOL_INPUT_DELTA, index, null, null, null, delta.path("partial_json").asString(""), 0, 0);
        }
        return null;
    }

    record ParsedEvent(Kind kind, int index, String toolCallId, String toolName, String text, String partialJson, int inputTokens, int outputTokens) {
        enum Kind {
            MESSAGE_START, TOOL_CALL_START, TEXT_DELTA, TOOL_INPUT_DELTA, BLOCK_STOP, MESSAGE_DELTA, MESSAGE_STOP
        }
    }

    /** One in-flight streaming call -- runs entirely on its own virtual thread (see {@link #startGeneration}). */
    private final class StreamRun {
        private final LlmCompletionRequest request;
        private final StreamingLlmListener listener;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean terminalDelivered = new AtomicBoolean(false);

        private StreamRun(LlmCompletionRequest request, StreamingLlmListener listener) {
            this.request = request;
            this.listener = listener;
        }

        void execute() {
            HttpRequest httpRequest;
            try {
                httpRequest = HttpRequest.newBuilder(URI.create(baseUrl + MESSAGES_PATH))
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", ANTHROPIC_VERSION)
                        .header("content-type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(buildRequestBody(request))))
                        .build();
            } catch (RuntimeException ex) {
                deliverError(ex);
                return;
            }

            try {
                HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() >= 400) {
                    deliverError(new LlmProviderException(LlmProviderType.ANTHROPIC, "Anthropic streaming request failed with status " + response.statusCode()));
                    return;
                }
                readEventStream(response.body());
            } catch (IOException ex) {
                if (cancelled.get()) {
                    deliverCanceled();
                } else {
                    log.warn("Anthropic streaming call failed", ex);
                    deliverError(ex);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                deliverCanceled();
            } catch (RuntimeException ex) {
                deliverError(ex);
            }
        }

        private void readEventStream(InputStream body) throws IOException {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String currentEvent = null;
                String line;
                while (!cancelled.get() && (line = reader.readLine()) != null) {
                    if (line.startsWith("event:")) {
                        currentEvent = line.substring(6).trim();
                    } else if (line.startsWith("data:") && currentEvent != null) {
                        handleEvent(currentEvent, line.substring(5).trim());
                        if (terminalDelivered.get()) {
                            return;
                        }
                    } else if (line.isBlank()) {
                        currentEvent = null;
                    }
                }
                if (cancelled.get()) {
                    deliverCanceled();
                }
            }
        }

        private int capturedInputTokens = 0;
        private int capturedOutputTokens = 0;

        private void handleEvent(String eventName, String dataJson) {
            ParsedEvent event = parseEvent(eventName, dataJson, objectMapper);
            if (event == null) {
                return;
            }
            switch (event.kind()) {
                case MESSAGE_START -> capturedInputTokens = event.inputTokens();
                case TOOL_CALL_START -> listener.onToolCallStart(event.index(), event.toolCallId(), event.toolName());
                case TEXT_DELTA -> listener.onTextDelta(event.text());
                case TOOL_INPUT_DELTA -> listener.onToolCallArgumentsDelta(event.index(), event.partialJson());
                case BLOCK_STOP -> listener.onToolCallComplete(event.index());
                case MESSAGE_DELTA -> capturedOutputTokens = event.outputTokens();
                case MESSAGE_STOP -> deliverComplete();
            }
        }

        private void deliverComplete() {
            if (terminalDelivered.compareAndSet(false, true)) {
                listener.onUsage(capturedInputTokens, capturedOutputTokens);
                listener.onComplete();
            }
        }

        private void deliverCanceled() {
            if (terminalDelivered.compareAndSet(false, true)) {
                listener.onCanceled(capturedInputTokens, capturedOutputTokens);
            }
        }

        private void deliverError(Throwable error) {
            if (terminalDelivered.compareAndSet(false, true)) {
                listener.onError(error);
            }
        }
    }
}
