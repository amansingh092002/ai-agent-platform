package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full end-to-end coverage of {@link AnthropicStreamingLlmProvider} against a real local HTTP
 * server emitting a literal Anthropic-shaped SSE response -- never the real Anthropic API, per the
 * phase's "no real external provider calls in CI" requirement, but a genuine HTTP/SSE round trip
 * (unlike the pure parser unit tests in {@link AnthropicStreamingLlmProviderTest}), using the JDK's
 * built-in {@code com.sun.net.httpserver.HttpServer} -- no new test dependency.
 */
class AnthropicStreamingLlmProviderIntegrationTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String startServerReturning(String sseBody) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/messages", exchange -> respondWithSse(exchange, sseBody));
        server.start();
        return "http://localhost:" + server.getAddress().getPort();
    }

    private void respondWithSse(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.getResponseBody().close();
    }

    private LlmCompletionRequest simpleRequest() {
        return new LlmCompletionRequest(
                "claude-sonnet-5", "You are helpful.", List.of(new LlmMessage(LlmMessageRole.USER, "Hi")), 0.7, 500, List.of());
    }

    private record CapturedEvents(
            List<String> textDeltas,
            List<String> toolCallStarts,
            List<String> toolArgDeltas,
            List<Integer> toolCallCompletes,
            AtomicReference<int[]> usage,
            AtomicReference<Throwable> error,
            AtomicReference<int[]> canceledUsage,
            CountDownLatch terminal) {

        static CapturedEvents create() {
            return new CapturedEvents(
                    new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                    new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>(), new CountDownLatch(1));
        }

        StreamingLlmProvider.StreamingLlmListener asListener() {
            return new StreamingLlmProvider.StreamingLlmListener() {
                @Override
                public void onTextDelta(String textDelta) {
                    textDeltas.add(textDelta);
                }

                @Override
                public void onToolCallStart(int blockIndex, String toolCallId, String toolName) {
                    toolCallStarts.add(blockIndex + ":" + toolCallId + ":" + toolName);
                }

                @Override
                public void onToolCallArgumentsDelta(int blockIndex, String partialJsonDelta) {
                    toolArgDeltas.add(blockIndex + ":" + partialJsonDelta);
                }

                @Override
                public void onToolCallComplete(int blockIndex) {
                    toolCallCompletes.add(blockIndex);
                }

                @Override
                public void onUsage(int inputTokens, int outputTokens) {
                    usage.set(new int[] {inputTokens, outputTokens});
                }

                @Override
                public void onComplete() {
                    terminal.countDown();
                }

                @Override
                public void onCanceled(int inputTokensSoFar, int outputTokensSoFar) {
                    canceledUsage.set(new int[] {inputTokensSoFar, outputTokensSoFar});
                    terminal.countDown();
                }

                @Override
                public void onError(Throwable ex) {
                    error.set(ex);
                    terminal.countDown();
                }
            };
        }
    }

    private String sse(String event, String data) {
        return "event: " + event + "\ndata: " + data + "\n\n";
    }

    @Test
    void aPlainTextResponseStreamsTokensThenCompletesWithUsage() throws Exception {
        String body = sse("message_start", "{\"message\":{\"usage\":{\"input_tokens\":10}}}")
                + sse("content_block_delta", "{\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}")
                + sse("content_block_delta", "{\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\" there\"}}")
                + sse("content_block_stop", "{\"index\":0}")
                + sse("message_delta", "{\"usage\":{\"output_tokens\":5}}")
                + sse("message_stop", "{}");
        String baseUrl = startServerReturning(body);
        AnthropicStreamingLlmProvider provider = new AnthropicStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.textDeltas()).containsExactly("Hello", " there");
        assertThat(events.usage().get()).containsExactly(10, 5);
        assertThat(events.error().get()).isNull();
    }

    @Test
    void aToolCallAcrossMultipleDeltasIsAssembledWithConsistentIndexAndId() throws Exception {
        String body = sse("message_start", "{\"message\":{\"usage\":{\"input_tokens\":8}}}")
                + sse("content_block_start", "{\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"check_availability\"}}")
                + sse("content_block_delta", "{\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"date\\\":\"}}")
                + sse("content_block_delta", "{\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"\\\"2026-01-01\\\"}\"}}")
                + sse("content_block_stop", "{\"index\":0}")
                + sse("message_delta", "{\"usage\":{\"output_tokens\":12}}")
                + sse("message_stop", "{}");
        String baseUrl = startServerReturning(body);
        AnthropicStreamingLlmProvider provider = new AnthropicStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.toolCallStarts()).containsExactly("0:toolu_1:check_availability");
        assertThat(events.toolArgDeltas()).hasSize(2);
        assertThat(String.join("", events.toolArgDeltas().stream().map(s -> s.substring(2)).toList()))
                .isEqualTo("{\"date\":\"2026-01-01\"}");
        assertThat(events.toolCallCompletes()).containsExactly(0);
    }

    @Test
    void aProviderErrorStatusReportsOnErrorNotOnComplete() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            byte[] bytes = "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().close();
        });
        server.start();
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        AnthropicStreamingLlmProvider provider = new AnthropicStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.error().get()).isNotNull();
    }

    @Test
    void anUnconfiguredApiKeyReportsOnErrorImmediatelyWithoutAnyNetworkCall() {
        AnthropicStreamingLlmProvider provider = new AnthropicStreamingLlmProvider("", "http://localhost:1", 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.error().get()).isNotNull();
    }

    @Test
    void cancellingBeforeTheStreamFinishesReportsOnCanceledNotOnErrorOrOnComplete() throws Exception {
        // A deliberately slow/never-ending stream (server never closes the body) -- cancellation
        // must interrupt the read and report onCanceled, never onComplete/onError.
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        CountDownLatch serverStarted = new CountDownLatch(1);
        server.createContext("/v1/messages", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(sse("message_start", "{\"message\":{\"usage\":{\"input_tokens\":3}}}").getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            serverStarted.countDown();
            try {
                Thread.sleep(10_000); // held open until the test cancels and tears the server down
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseBody().close();
        });
        server.start();
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        AnthropicStreamingLlmProvider provider = new AnthropicStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        StreamingLlmProvider.StreamingHandle handle = provider.startGeneration(simpleRequest(), events.asListener());
        serverStarted.await(5, TimeUnit.SECONDS);
        Thread.sleep(200); // let the message_start event actually get parsed before cancelling
        handle.cancel();

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.canceledUsage().get()).isNotNull();
        assertThat(events.error().get()).isNull();
    }
}
