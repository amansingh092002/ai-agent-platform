package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Full end-to-end coverage of {@link OpenAiStreamingLlmProvider} against a real local HTTP server
 * emitting a literal OpenAI-shaped SSE response -- never the real OpenAI API, per the phase's "no
 * real external provider calls in CI" requirement, using the JDK's built-in {@code
 * com.sun.net.httpserver.HttpServer} (no new test dependency), mirroring {@code
 * AnthropicStreamingLlmProviderIntegrationTest} exactly.
 */
class OpenAiStreamingLlmProviderIntegrationTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String startServerReturning(String sseBody) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> respondWithSse(exchange, sseBody));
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
                "gpt-4o", "You are helpful.", List.of(new LlmMessage(LlmMessageRole.USER, "Hi")), 0.7, 500, List.of());
    }

    private String sse(String json) {
        return "data: " + json + "\n\n";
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

    @Test
    void aPlainTextResponseStreamsTokensThenCompletesWithUsage() throws Exception {
        String body = sse("{\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"Hello\"},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\" there\"},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}")
                + sse("{\"choices\":[],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}")
                + sse("[DONE]");
        String baseUrl = startServerReturning(body);
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.textDeltas()).containsExactly("Hello", " there");
        assertThat(events.usage().get()).containsExactly(10, 5);
        assertThat(events.error().get()).isNull();
    }

    @Test
    void aToolCallAcrossMultipleDeltasIsAssembledAndCompletedOnFinishReason() throws Exception {
        String body = sse("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\","
                        + "\"function\":{\"name\":\"check_availability\",\"arguments\":\"\"}}]},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{\\\"date\\\":\"}}]},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"2026-01-01\\\"}\"}}]},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}")
                + sse("{\"choices\":[],\"usage\":{\"prompt_tokens\":8,\"completion_tokens\":12,\"total_tokens\":20}}")
                + sse("[DONE]");
        String baseUrl = startServerReturning(body);
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.toolCallStarts()).containsExactly("0:call_1:check_availability");
        assertThat(String.join("", events.toolArgDeltas().stream().map(s -> s.substring(2)).toList()))
                .isEqualTo("{\"date\":\"2026-01-01\"}");
        assertThat(events.toolCallCompletes()).containsExactly(0);
    }

    @Test
    void multipleConcurrentToolCallIndicesAreEachCompletedOnce() throws Exception {
        String body = sse("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"function\":{\"name\":\"a\",\"arguments\":\"{}\"}}]},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"call_2\",\"function\":{\"name\":\"b\",\"arguments\":\"{}\"}}]},\"finish_reason\":null}]}")
                + sse("{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}")
                + sse("[DONE]");
        String baseUrl = startServerReturning(body);
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.toolCallCompletes()).containsExactlyInAnyOrder(0, 1);
    }

    @Test
    void aProviderErrorStatusReportsOnErrorNotOnComplete() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] bytes = "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.getResponseBody().close();
        });
        server.start();
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.error().get()).isNotNull();
    }

    @Test
    void aStreamThatEndsWithoutADoneMarkerReportsAnErrorRatherThanSilentSuccess() throws Exception {
        // No "[DONE]" ever sent -- a truncated/malformed stream must never look like a clean completion.
        String body = sse("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hello\"},\"finish_reason\":null}]}");
        String baseUrl = startServerReturning(body);
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.error().get()).isNotNull();
    }

    @Test
    void anUnconfiguredApiKeyReportsOnErrorImmediatelyWithoutAnyNetworkCall() {
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("", "http://localhost:1", 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        provider.startGeneration(simpleRequest(), events.asListener());

        assertThat(events.error().get()).isNotNull();
    }

    @Test
    void cancellingBeforeTheStreamFinishesReportsOnCanceledNotOnErrorOrOnComplete() throws Exception {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        CountDownLatch serverStarted = new CountDownLatch(1);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(sse("{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hi\"},\"finish_reason\":null}]}").getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            serverStarted.countDown();
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseBody().close();
        });
        server.start();
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        OpenAiStreamingLlmProvider provider = new OpenAiStreamingLlmProvider("test-key", baseUrl, 5, JsonMapper.builder().build());
        CapturedEvents events = CapturedEvents.create();

        StreamingLlmProvider.StreamingHandle handle = provider.startGeneration(simpleRequest(), events.asListener());
        serverStarted.await(5, TimeUnit.SECONDS);
        Thread.sleep(200);
        handle.cancel();

        assertThat(events.terminal().await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(events.canceledUsage().get()).isNotNull();
        assertThat(events.error().get()).isNull();
    }
}
