package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real HTTP-level coverage of {@link AnthropicLlmProvider#complete}, using {@link
 * MockRestServiceServer} (already part of {@code spring-test}, on the classpath via {@code
 * spring-boot-starter-webmvc-test} -- no new test dependency) bound to the exact {@link
 * RestClient} the provider uses internally -- the real request-building, response-parsing, and
 * error-handling code paths are exercised end to end; the real Anthropic API is never called.
 * Connection-failure/timeout coverage uses a real (loopback) socket instead, since a mock
 * request factory has no transport layer to time out on.
 */
class AnthropicLlmProviderTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(AnthropicLlmProvider provider, MockRestServiceServer server) {
    }

    private Fixture mockedProvider(String apiKey) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.anthropic.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AnthropicLlmProvider provider = new AnthropicLlmProvider(apiKey, builder.build(), objectMapper);
        return new Fixture(provider, server);
    }

    private String anthropicSuccessBody(String model, String text, int inputTokens, int outputTokens) {
        return """
                {
                  "id": "msg_01",
                  "type": "message",
                  "role": "assistant",
                  "model": "%s",
                  "content": [{"type": "text", "text": "%s"}],
                  "stop_reason": "end_turn",
                  "usage": {"input_tokens": %d, "output_tokens": %d}
                }
                """
                .formatted(model, text, inputTokens, outputTokens);
    }

    // ---- normalization mapping (unchanged from the original stub-era coverage) ----

    @Test
    void normalizesRawAnthropicResponseIntoProviderAgnosticShape() {
        AnthropicLlmProvider provider = mockedProvider("").provider();
        var raw = new AnthropicLlmProvider.AnthropicMessageResponse(
                "claude-sonnet-5",
                List.of(new AnthropicLlmProvider.AnthropicMessageResponse.ContentBlock("text", "Hello there")),
                new AnthropicLlmProvider.AnthropicMessageResponse.Usage(15, 9));

        LlmCompletionResponse normalized = provider.normalize(raw);

        assertThat(normalized.text()).isEqualTo("Hello there");
        assertThat(normalized.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(normalized.model()).isEqualTo("claude-sonnet-5");
        assertThat(normalized.inputTokens()).isEqualTo(15);
        assertThat(normalized.outputTokens()).isEqualTo(9);
        // Anthropic's API reports input/output separately with no total -- normalization must sum them.
        assertThat(normalized.totalTokens()).isEqualTo(24);
    }

    @Test
    void normalizeHandlesNoContentBlocksGracefully() {
        AnthropicLlmProvider provider = mockedProvider("").provider();
        var raw = new AnthropicLlmProvider.AnthropicMessageResponse(
                "claude-sonnet-5", List.of(), new AnthropicLlmProvider.AnthropicMessageResponse.Usage(5, 0));

        LlmCompletionResponse normalized = provider.normalize(raw);

        assertThat(normalized.text()).isEmpty();
    }

    // ---- 1: successful completion / 2: correct request payload / 3: correct model selection / 4: API key configuration ----

    @Test
    void sendsTheCorrectRequestPayloadHeadersAndModelThenParsesTheSuccessfulResponse() {
        Fixture fx = mockedProvider("sk-ant-test-key-123");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("x-api-key", "sk-ant-test-key-123"))
                .andExpect(header("anthropic-version", "2023-06-01"))
                .andExpect(jsonPath("$.model").value("claude-sonnet-5"))
                .andExpect(jsonPath("$.max_tokens").value(500))
                .andExpect(jsonPath("$.temperature").value(0.7))
                .andExpect(jsonPath("$.system").value("You are helpful."))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value("Hello"))
                .andRespond(withSuccess(anthropicSuccessBody("claude-sonnet-5", "Hi there!", 12, 6), MediaType.APPLICATION_JSON));

        LlmCompletionRequest request = new LlmCompletionRequest(
                "claude-sonnet-5", "You are helpful.", List.of(new LlmMessage(LlmMessageRole.USER, "Hello")), 0.7, 500);

        LlmCompletionResponse response = fx.provider().complete(request);

        assertThat(response.text()).isEqualTo("Hi there!");
        assertThat(response.provider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(response.model()).isEqualTo("claude-sonnet-5");
        fx.server().verify();
    }

    // ---- 12: token usage extraction ----

    @Test
    void extractsInputOutputAndTotalTokenUsageFromTheRealResponseShape() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(anthropicSuccessBody("claude-sonnet-5", "ok", 100, 42), MediaType.APPLICATION_JSON));

        LlmCompletionResponse response =
                fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.5, 200));

        assertThat(response.inputTokens()).isEqualTo(100);
        assertThat(response.outputTokens()).isEqualTo(42);
        assertThat(response.totalTokens()).isEqualTo(142);
    }

    // ---- 5: missing API key ----

    @Test
    void missingApiKeyFailsImmediatelyWithoutAnyNetworkCall() {
        Fixture fx = mockedProvider(""); // no .expect(...) at all -- any HTTP attempt fails the mock server

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("ANTHROPIC_API_KEY");
        fx.server().verify();
    }

    // ---- 6: provider authentication failure ----

    @Test
    void providerAuthenticationFailureIsMappedSafely() {
        Fixture fx = mockedProvider("bad-key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("authentication failed")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("bad-key"));
    }

    // ---- 7: provider 4xx (invalid request) ----

    @Test
    void provider4xxIsMappedAsInvalidRequest() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"max_tokens too large\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 999_999)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("invalid request");
    }

    // ---- rate limit from provider ----

    @Test
    void providerRateLimitIsMappedSafely() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"rate limited\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("rate limited");
    }

    // ---- 8: provider 5xx / provider unavailable ----

    @Test
    void provider5xxIsMappedAsProviderServerError() {
        Fixture fx = mockedProvider("key");
        fx.server().expect(requestTo("https://api.anthropic.com/v1/messages")).andRespond(withServerError());

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("provider server error");
    }

    // ---- 9: provider timeout ----

    @Test
    void aHungServerCausesAReadTimeoutMappedSafely() throws Exception {
        try (ServerSocket serverSocket = new ServerSocket(0)) {
            Executors.newSingleThreadExecutor().submit(() -> {
                try (var socket = serverSocket.accept()) {
                    // Accept the TCP connection but never write a response -- the client's read
                    // timeout, not a connection refusal, is what must fire here.
                    Thread.sleep(5000);
                } catch (IOException | InterruptedException ignored) {
                    // Test is tearing down; nothing to act on.
                }
            });

            RestClient realClient =
                    AnthropicLlmProvider.buildRestClient("http://localhost:" + serverSocket.getLocalPort(), 2, 1);
            AnthropicLlmProvider provider = new AnthropicLlmProvider("key", realClient, objectMapper);

            assertThatThrownBy(() -> provider.complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                    .isInstanceOf(LlmProviderException.class)
                    .hasMessageContaining("timed out");
        }
    }

    // ---- 10: connection failure ----

    @Test
    void anUnreachableAddressIsMappedAsConnectionFailure() {
        // Port 1 is a reserved, essentially-never-listening TCP port -- a real connection refusal,
        // not a mock. No real Anthropic host is contacted.
        RestClient realClient = AnthropicLlmProvider.buildRestClient("http://127.0.0.1:1", 2, 5);
        AnthropicLlmProvider provider = new AnthropicLlmProvider("key", realClient, objectMapper);

        assertThatThrownBy(() -> provider.complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("connection failed");
    }

    // ---- 11: malformed/unexpected provider response ----

    @Test
    void aNonJsonSuccessBodyIsTreatedAsAMalformedResponseNotACrash() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess("this is not json", MediaType.TEXT_PLAIN));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("Unable to parse");
    }

    @Test
    void aResponseMissingTheUsageFieldIsTreatedAsAnUnexpectedShapeNotACrash() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withSuccess(
                        "{\"model\":\"claude-sonnet-5\",\"content\":[{\"type\":\"text\",\"text\":\"hi\"}]}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("unexpected response shape");
    }

    // ---- 17: no secret leakage in logs/errors ----

    @Test
    void apiKeyNeverAppearsInToStringOrAnyExceptionMessage() {
        String secret = "sk-ant-super-secret-value-456";
        Fixture fx = mockedProvider(secret);
        fx.server()
                .expect(requestTo("https://api.anthropic.com/v1/messages"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"type\":\"error\",\"error\":{\"message\":\"nope\"}}"));

        assertThat(fx.provider().toString()).doesNotContain(secret);
        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("claude-sonnet-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(secret));
    }
}
