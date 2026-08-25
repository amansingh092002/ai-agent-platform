package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Covers Anthropic's SSE event parsing in isolation -- no real HTTP connection ever opened, per the phase's "deterministic local fakes" testing requirement for streaming providers. */
class AnthropicStreamingLlmProviderTest {

    private final tools.jackson.databind.ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void messageStartCapturesInputTokens() {
        String data = "{\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":42}}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("message_start", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.MESSAGE_START);
        assertThat(event.inputTokens()).isEqualTo(42);
    }

    @Test
    void aTextDeltaCarriesTheIncrementalToken() {
        String data = "{\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("content_block_delta", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.TEXT_DELTA);
        assertThat(event.text()).isEqualTo("Hello");
    }

    @Test
    void aToolInputDeltaCarriesThePartialJson() {
        String data = "{\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"da\"}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("content_block_delta", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.TOOL_INPUT_DELTA);
        assertThat(event.partialJson()).isEqualTo("{\"da");
    }

    @Test
    void messageDeltaCapturesOutputTokens() {
        String data = "{\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":17}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("message_delta", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.MESSAGE_DELTA);
        assertThat(event.outputTokens()).isEqualTo(17);
    }

    @Test
    void aToolUseContentBlockStartCapturesTheIdAndName() {
        String data = "{\"index\":1,\"content_block\":{\"type\":\"tool_use\",\"id\":\"toolu_123\",\"name\":\"check_availability\",\"input\":{}}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("content_block_start", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.TOOL_CALL_START);
        assertThat(event.index()).isEqualTo(1);
        assertThat(event.toolCallId()).isEqualTo("toolu_123");
        assertThat(event.toolName()).isEqualTo("check_availability");
    }

    @Test
    void aTextContentBlockStartCarriesNothingAndIsIgnored() {
        String data = "{\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}";

        assertThat(AnthropicStreamingLlmProvider.parseEvent("content_block_start", data, objectMapper)).isNull();
    }

    @Test
    void aContentBlockStopCarriesItsIndex() {
        String data = "{\"index\":1}";

        var event = AnthropicStreamingLlmProvider.parseEvent("content_block_stop", data, objectMapper);

        assertThat(event.kind()).isEqualTo(AnthropicStreamingLlmProvider.ParsedEvent.Kind.BLOCK_STOP);
        assertThat(event.index()).isEqualTo(1);
    }

    @Test
    void toolCallDeltasCarryTheirOwnBlockIndex() {
        String data = "{\"index\":2,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"ta\"}}";

        var event = AnthropicStreamingLlmProvider.parseEvent("content_block_delta", data, objectMapper);

        assertThat(event.index()).isEqualTo(2);
    }

    @Test
    void anUnrecognizedEventNameIsIgnoredRatherThanThrowing() {
        assertThat(AnthropicStreamingLlmProvider.parseEvent("ping", "{}", objectMapper)).isNull();
    }

    @Test
    void malformedJsonIsIgnoredRatherThanThrowing() {
        assertThat(AnthropicStreamingLlmProvider.parseEvent("message_start", "not json", objectMapper)).isNull();
    }
}
