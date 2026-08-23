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
 * Real HTTP-level coverage of {@link OpenAiLlmProvider#complete}, mirroring {@link
 * AnthropicLlmProviderTest} exactly -- see its class Javadoc for the {@link MockRestServiceServer}
 * approach and why connection-failure/timeout coverage uses a real loopback socket instead.
 */
class OpenAiLlmProviderTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(OpenAiLlmProvider provider, MockRestServiceServer server) {
    }

    private Fixture mockedProvider(String apiKey) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.openai.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenAiLlmProvider provider = new OpenAiLlmProvider(apiKey, builder.build(), objectMapper);
        return new Fixture(provider, server);
    }

    private String openAiSuccessBody(String model, String text, int promptTokens, int completionTokens, int totalTokens) {
        return """
                {
                  "id": "chatcmpl-1",
                  "object": "chat.completion",
                  "model": "%s",
                  "choices": [{"index": 0, "message": {"role": "assistant", "content": "%s"}, "finish_reason": "stop"}],
                  "usage": {"prompt_tokens": %d, "completion_tokens": %d, "total_tokens": %d}
                }
                """
                .formatted(model, text, promptTokens, completionTokens, totalTokens);
    }

    // ---- normalization mapping (unchanged from the original stub-era coverage) ----

    @Test
    void normalizesRawOpenAiResponseIntoProviderAgnosticShape() {
        OpenAiLlmProvider provider = mockedProvider("").provider();
        var raw = new OpenAiLlmProvider.OpenAiChatCompletionResponse(
                "gpt-5",
                List.of(new OpenAiLlmProvider.OpenAiChatCompletionResponse.Choice(
                        new OpenAiLlmProvider.OpenAiChatCompletionResponse.Message("assistant", "Hello there"))),
                new OpenAiLlmProvider.OpenAiChatCompletionResponse.Usage(12, 8, 20));

        LlmCompletionResponse normalized = provider.normalize(raw);

        assertThat(normalized.text()).isEqualTo("Hello there");
        assertThat(normalized.provider()).isEqualTo(LlmProviderType.OPENAI);
        assertThat(normalized.model()).isEqualTo("gpt-5");
        assertThat(normalized.inputTokens()).isEqualTo(12);
        assertThat(normalized.outputTokens()).isEqualTo(8);
        assertThat(normalized.totalTokens()).isEqualTo(20);
    }

    @Test
    void normalizeHandlesNoChoicesGracefully() {
        OpenAiLlmProvider provider = mockedProvider("").provider();
        var raw = new OpenAiLlmProvider.OpenAiChatCompletionResponse(
                "gpt-5", List.of(), new OpenAiLlmProvider.OpenAiChatCompletionResponse.Usage(5, 0, 5));

        LlmCompletionResponse normalized = provider.normalize(raw);

        assertThat(normalized.text()).isEmpty();
    }

    // ---- 1: successful completion / 2: correct request payload / 3: correct model selection / 4: API key configuration ----

    @Test
    void sendsTheCorrectRequestPayloadHeadersAndModelThenParsesTheSuccessfulResponse() {
        Fixture fx = mockedProvider("sk-test-key-123");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer sk-test-key-123"))
                .andExpect(jsonPath("$.model").value("gpt-5"))
                .andExpect(jsonPath("$.max_tokens").value(500))
                .andExpect(jsonPath("$.temperature").value(0.7))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[0].content").value("You are helpful."))
                .andExpect(jsonPath("$.messages[1].role").value("user"))
                .andExpect(jsonPath("$.messages[1].content").value("Hello"))
                .andRespond(withSuccess(openAiSuccessBody("gpt-5", "Hi there!", 12, 6, 18), MediaType.APPLICATION_JSON));

        LlmCompletionRequest request = new LlmCompletionRequest(
                "gpt-5", "You are helpful.", List.of(new LlmMessage(LlmMessageRole.USER, "Hello")), 0.7, 500);

        LlmCompletionResponse response = fx.provider().complete(request);

        assertThat(response.text()).isEqualTo("Hi there!");
        assertThat(response.provider()).isEqualTo(LlmProviderType.OPENAI);
        assertThat(response.model()).isEqualTo("gpt-5");
        fx.server().verify();
    }

    // ---- 12: token usage extraction ----

    @Test
    void extractsPromptCompletionAndTotalTokenUsageFromTheRealResponseShape() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withSuccess(openAiSuccessBody("gpt-5", "ok", 100, 42, 142), MediaType.APPLICATION_JSON));

        LlmCompletionResponse response = fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.5, 200));

        assertThat(response.inputTokens()).isEqualTo(100);
        assertThat(response.outputTokens()).isEqualTo(42);
        assertThat(response.totalTokens()).isEqualTo(142);
    }

    // ---- 5: missing API key ----

    @Test
    void missingApiKeyFailsImmediatelyWithoutAnyNetworkCall() {
        Fixture fx = mockedProvider("");

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("OPENAI_API_KEY");
        fx.server().verify();
    }

    // ---- 6: provider authentication failure ----

    @Test
    void providerAuthenticationFailureIsMappedSafely() {
        Fixture fx = mockedProvider("bad-key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"Incorrect API key provided\",\"type\":\"invalid_request_error\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("authentication failed")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("bad-key"));
    }

    // ---- 7: provider 4xx (invalid request) ----

    @Test
    void provider4xxIsMappedAsInvalidRequest() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"invalid model\",\"type\":\"invalid_request_error\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("not-a-real-model", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("invalid request");
    }

    // ---- rate limit from provider ----

    @Test
    void providerRateLimitIsMappedSafely() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"rate limit reached\",\"type\":\"rate_limit_error\"}}"));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("rate limited");
    }

    // ---- 8: provider 5xx / provider unavailable ----

    @Test
    void provider5xxIsMappedAsProviderServerError() {
        Fixture fx = mockedProvider("key");
        fx.server().expect(requestTo("https://api.openai.com/v1/chat/completions")).andRespond(withServerError());

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("provider server error");
    }

    // ---- 9: provider timeout ----

    @Test
    void aHungServerCausesAReadTimeoutMappedSafely() throws Exception {
        try (ServerSocket serverSocket = new ServerSocket(0)) {
            Executors.newSingleThreadExecutor().submit(() -> {
                try (var socket = serverSocket.accept()) {
                    Thread.sleep(5000);
                } catch (IOException | InterruptedException ignored) {
                    // Test is tearing down; nothing to act on.
                }
            });

            RestClient realClient =
                    OpenAiLlmProvider.buildRestClient("http://localhost:" + serverSocket.getLocalPort(), 2, 1);
            OpenAiLlmProvider provider = new OpenAiLlmProvider("key", realClient, objectMapper);

            assertThatThrownBy(() -> provider.complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                    .isInstanceOf(LlmProviderException.class)
                    .hasMessageContaining("timed out");
        }
    }

    // ---- 10: connection failure ----

    @Test
    void anUnreachableAddressIsMappedAsConnectionFailure() {
        RestClient realClient = OpenAiLlmProvider.buildRestClient("http://127.0.0.1:1", 2, 5);
        OpenAiLlmProvider provider = new OpenAiLlmProvider("key", realClient, objectMapper);

        assertThatThrownBy(() -> provider.complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("connection failed");
    }

    // ---- 11: malformed/unexpected provider response ----

    @Test
    void aNonJsonSuccessBodyIsTreatedAsAMalformedResponseNotACrash() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withSuccess("this is not json", MediaType.TEXT_PLAIN));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("Unable to parse");
    }

    @Test
    void aResponseMissingChoicesIsTreatedAsAnUnexpectedShapeNotACrash() {
        Fixture fx = mockedProvider("key");
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withSuccess(
                        "{\"model\":\"gpt-5\",\"usage\":{\"prompt_tokens\":1,\"completion_tokens\":1,\"total_tokens\":2}}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .hasMessageContaining("unexpected response shape");
    }

    // ---- 17: no secret leakage in logs/errors ----

    @Test
    void apiKeyNeverAppearsInToStringOrAnyExceptionMessage() {
        String secret = "sk-super-secret-value-123";
        Fixture fx = mockedProvider(secret);
        fx.server()
                .expect(requestTo("https://api.openai.com/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"message\":\"nope\"}}"));

        assertThat(fx.provider().toString()).doesNotContain(secret);
        assertThatThrownBy(() -> fx.provider().complete(new LlmCompletionRequest("gpt-5", "sys", List.of(), 0.7, 100)))
                .isInstanceOf(LlmProviderException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain(secret));
    }
}
