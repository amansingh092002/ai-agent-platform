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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real OpenAI Chat Completions API streaming ({@code "stream": true}) -- the second concrete
 * {@link StreamingLlmProvider} adapter (alongside {@link AnthropicStreamingLlmProvider}), letting
 * an agent configured for {@link LlmProviderType#OPENAI} also use the realtime voice streaming
 * path; {@code RealtimeAgentTurn} already resolves whichever registered provider matches the
 * agent's own configured {@code Agent#getProvider()} (see that class), so registering this bean is
 * the entire "provider routing" story -- no separate routing table exists or is needed.
 *
 * <p>Does NOT modify {@link OpenAiLlmProvider} (the existing non-streaming adapter) at all -- a
 * separate class, separate HTTP call, separate everything, exactly like {@link
 * AnthropicStreamingLlmProvider} sits beside {@link AnthropicLlmProvider}. Uses the JDK's {@link
 * HttpClient} directly (not Spring's {@code RestClient}), for the same "must incrementally consume
 * a still-downloading response body" reason {@code AnthropicStreamingLlmProvider} already
 * documents.
 *
 * <p><strong>OpenAI's streaming shape is meaningfully different from Anthropic's</strong> (a real
 * gap the phase's own "keep LlmProvider and StreamingLlmProvider separate, do not duplicate
 * provider authentication logic unnecessarily" guidance still lets this class handle on its own
 * terms):
 *
 * <ul>
 *   <li>Every line is a bare {@code data: <json>} payload -- no named {@code event:} lines.
 *   <li>The stream ends with a literal {@code data: [DONE]} line, not a distinct "stop" event
 *       type -- {@link StreamingLlmListener#onComplete()} is deferred until this literal marker
 *       (or, defensively, natural end-of-stream) is actually seen, never merely on {@code
 *       finish_reason} becoming non-null (a usage-only trailer chunk can still follow that).
 *   <li>A tool call's {@code id}/{@code function.name} appear ONLY on the first delta for that
 *       {@code tool_calls[].index}; every following delta for the same index carries only a
 *       {@code function.arguments} fragment. There is no per-tool-call "this one is done" event
 *       (unlike Anthropic's {@code content_block_stop}) -- every started index is completed
 *       together, once, when {@code finish_reason} arrives.
 *   <li>Usage is only present in the stream at all when the request opts in via {@code
 *       stream_options.include_usage}, which this adapter always sets -- otherwise every
 *       streamed OpenAI call would silently report zero tokens.
 * </ul>
 */
@Component
public class OpenAiStreamingLlmProvider implements StreamingLlmProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiStreamingLlmProvider.class);
    private static final String CHAT_COMPLETIONS_PATH = "/v1/chat/completions";
    private static final String DONE_MARKER = "[DONE]";

    private final String apiKey;
    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenAiStreamingLlmProvider(
            @Value("${OPENAI_API_KEY:}") String apiKey,
            @Value("${app.llm.openai.base-url:https://api.openai.com}") String baseUrl,
            @Value("${app.llm.openai.connect-timeout-seconds:10}") long connectTimeoutSeconds,
            ObjectMapper objectMapper) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(connectTimeoutSeconds)).build();
    }

    @Override
    public LlmProviderType getProviderType() {
        return LlmProviderType.OPENAI;
    }

    @Override
    public StreamingHandle startGeneration(LlmCompletionRequest request, StreamingLlmListener listener) {
        if (apiKey == null || apiKey.isBlank()) {
            listener.onError(new LlmProviderException(LlmProviderType.OPENAI, "OPENAI_API_KEY is not configured"));
            return () -> { };
        }
        StreamRun run = new StreamRun(request, listener);
        Thread worker = Thread.ofVirtual().name("openai-stream-" + System.identityHashCode(run)).start(run::execute);
        return () -> {
            run.cancelled.set(true);
            worker.interrupt();
        };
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
        body.put("stream", true);
        // Without this, a streamed OpenAI response never reports token usage at all.
        body.put("stream_options", Map.of("include_usage", true));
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

    private Object toOpenAiMessage(LlmMessage message) {
        return switch (message.role()) {
            case USER -> Map.of("role", "user", "content", message.content());
            case ASSISTANT -> Map.of("role", "assistant", "content", message.content());
            case TOOL -> Map.of(
                    "role", "tool",
                    "tool_call_id", message.toolResult().toolCallId(),
                    "content", message.toolResult().success() ? message.toolResult().resultJson() : "Error: " + message.toolResult().errorMessage());
        };
    }

    /** Parses one {@code data: <json>} line's payload into zero or more application-level events -- package-visible and side-effect-free so it can be unit-tested directly against literal chunk payloads. A single chunk can legitimately carry more than one signal (e.g. a tool-call's id/name AND its first argument fragment together), so this returns a list, never a single event. */
    static List<ParsedEvent> parseChunk(String dataJson, ObjectMapper objectMapper) {
        List<ParsedEvent> events = new ArrayList<>();
        if (DONE_MARKER.equals(dataJson.trim())) {
            events.add(new ParsedEvent(ParsedEvent.Kind.DONE, 0, null, null, null, 0, 0));
            return events;
        }
        try {
            JsonNode root = objectMapper.readTree(dataJson);
            JsonNode usageNode = root.get("usage");
            if (usageNode != null && !usageNode.isNull()) {
                events.add(new ParsedEvent(
                        ParsedEvent.Kind.USAGE, 0, null, null, null,
                        usageNode.path("prompt_tokens").asInt(0), usageNode.path("completion_tokens").asInt(0)));
            }
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.isEmpty()) {
                return events;
            }
            JsonNode choice = choices.get(0);
            String finishReason = choice.path("finish_reason").asString(null);
            if (finishReason != null) {
                events.add(new ParsedEvent(ParsedEvent.Kind.FINISH, 0, null, null, null, 0, 0));
            }
            JsonNode delta = choice.get("delta");
            if (delta == null) {
                return events;
            }
            String content = delta.path("content").asString(null);
            if (content != null && !content.isEmpty()) {
                events.add(new ParsedEvent(ParsedEvent.Kind.TEXT_DELTA, 0, null, null, content, 0, 0));
            }
            JsonNode toolCalls = delta.get("tool_calls");
            if (toolCalls != null && toolCalls.isArray()) {
                for (JsonNode toolCallDelta : toolCalls) {
                    events.addAll(parseToolCallDelta(toolCallDelta));
                }
            }
            return events;
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private static List<ParsedEvent> parseToolCallDelta(JsonNode toolCallDelta) {
        List<ParsedEvent> events = new ArrayList<>();
        int index = toolCallDelta.path("index").asInt(0);
        String id = toolCallDelta.path("id").asString(null);
        JsonNode function = toolCallDelta.get("function");
        String name = function == null ? null : function.path("name").asString(null);
        if (id != null || name != null) {
            events.add(new ParsedEvent(ParsedEvent.Kind.TOOL_CALL_START, index, id, name, null, 0, 0));
        }
        String argumentsFragment = function == null ? null : function.path("arguments").asString(null);
        if (argumentsFragment != null && !argumentsFragment.isEmpty()) {
            events.add(new ParsedEvent(ParsedEvent.Kind.TOOL_CALL_ARGS_DELTA, index, null, null, argumentsFragment, 0, 0));
        }
        return events;
    }

    record ParsedEvent(Kind kind, int index, String toolCallId, String toolName, String text, int inputTokens, int outputTokens) {
        enum Kind {
            TEXT_DELTA, TOOL_CALL_START, TOOL_CALL_ARGS_DELTA, FINISH, USAGE, DONE
        }
    }

    private final class StreamRun {
        private final LlmCompletionRequest request;
        private final StreamingLlmListener listener;
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private final AtomicBoolean terminalDelivered = new AtomicBoolean(false);
        private final TreeSet<Integer> startedToolCallIndices = new TreeSet<>();
        private boolean toolCallsCompleted = false;
        private int inputTokens = 0;
        private int outputTokens = 0;

        private StreamRun(LlmCompletionRequest request, StreamingLlmListener listener) {
            this.request = request;
            this.listener = listener;
        }

        void execute() {
            HttpRequest httpRequest;
            try {
                httpRequest = HttpRequest.newBuilder(URI.create(baseUrl + CHAT_COMPLETIONS_PATH))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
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
                    deliverError(new LlmProviderException(LlmProviderType.OPENAI, "OpenAI streaming request failed with status " + response.statusCode()));
                    return;
                }
                readStream(response.body());
                if (!terminalDelivered.get() && !cancelled.get()) {
                    // The connection closed without ever seeing "data: [DONE]" -- a truncated/
                    // malformed stream is never silently treated as a successful completion.
                    deliverError(new LlmProviderException(LlmProviderType.OPENAI, "OpenAI stream ended without a completion marker"));
                }
            } catch (IOException ex) {
                if (cancelled.get()) {
                    deliverCanceled();
                } else {
                    log.warn("OpenAI streaming call failed", ex);
                    deliverError(ex);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                deliverCanceled();
            } catch (RuntimeException ex) {
                deliverError(ex);
            }
        }

        private void readStream(InputStream body) throws IOException {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String line;
                while (!cancelled.get() && (line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    for (ParsedEvent event : parseChunk(line.substring(5).trim(), objectMapper)) {
                        handleEvent(event);
                        if (terminalDelivered.get()) {
                            return;
                        }
                    }
                }
                if (cancelled.get()) {
                    deliverCanceled();
                }
            }
        }

        private void handleEvent(ParsedEvent event) {
            switch (event.kind()) {
                case TEXT_DELTA -> listener.onTextDelta(event.text());
                case TOOL_CALL_START -> {
                    startedToolCallIndices.add(event.index());
                    listener.onToolCallStart(event.index(), event.toolCallId(), event.toolName());
                }
                case TOOL_CALL_ARGS_DELTA -> listener.onToolCallArgumentsDelta(event.index(), event.text());
                case USAGE -> {
                    inputTokens = event.inputTokens();
                    outputTokens = event.outputTokens();
                }
                case FINISH -> completeToolCallsOnce();
                case DONE -> deliverComplete();
            }
        }

        /** OpenAI signals every tool call in the round is complete all at once (via {@code finish_reason}), never per index -- see the class Javadoc. */
        private void completeToolCallsOnce() {
            if (toolCallsCompleted) {
                return;
            }
            toolCallsCompleted = true;
            for (Integer index : startedToolCallIndices) {
                listener.onToolCallComplete(index);
            }
        }

        private void deliverComplete() {
            if (terminalDelivered.compareAndSet(false, true)) {
                completeToolCallsOnce(); // defensive -- FINISH should already have fired first in a well-formed stream
                listener.onUsage(inputTokens, outputTokens);
                listener.onComplete();
            }
        }

        private void deliverCanceled() {
            if (terminalDelivered.compareAndSet(false, true)) {
                listener.onCanceled(inputTokens, outputTokens);
            }
        }

        private void deliverError(Throwable error) {
            if (terminalDelivered.compareAndSet(false, true)) {
                listener.onError(error);
            }
        }
    }
}
