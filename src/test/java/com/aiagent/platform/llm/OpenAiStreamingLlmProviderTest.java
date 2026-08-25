package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Covers OpenAI's streaming chunk parsing in isolation -- no real HTTP connection ever opened, per the phase's "deterministic local fakes" testing requirement. OpenAI's shape genuinely differs from Anthropic's (no named events, a literal "[DONE]" terminator, tool calls completed all together via finish_reason rather than per-block) -- see OpenAiStreamingLlmProvider's Javadoc. */
class OpenAiStreamingLlmProviderTest {

    private final tools.jackson.databind.ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void aTextDeltaChunkProducesOneTextDeltaEvent() {
        String chunk = "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hello\"},\"finish_reason\":null}]}";

        var events = OpenAiStreamingLlmProvider.parseChunk(chunk, objectMapper);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.TEXT_DELTA);
        assertThat(events.get(0).text()).isEqualTo("Hello");
    }

    @Test
    void aToolCallsFirstChunkProducesBothAStartAndAnArgumentsDeltaEvent() {
        String chunk = "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\","
                + "\"function\":{\"name\":\"check_availability\",\"arguments\":\"{\"}}]},\"finish_reason\":null}]}";

        var events = OpenAiStreamingLlmProvider.parseChunk(chunk, objectMapper);

        assertThat(events).hasSize(2);
        assertThat(events.get(0).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.TOOL_CALL_START);
        assertThat(events.get(0).toolCallId()).isEqualTo("call_1");
        assertThat(events.get(0).toolName()).isEqualTo("check_availability");
        assertThat(events.get(1).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.TOOL_CALL_ARGS_DELTA);
        assertThat(events.get(1).text()).isEqualTo("{");
    }

    @Test
    void aSubsequentToolCallChunkOnlyCarriesAnArgumentsDeltaNoSecondStart() {
        String chunk = "{\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"date\\\":\"}}]},\"finish_reason\":null}]}";

        var events = OpenAiStreamingLlmProvider.parseChunk(chunk, objectMapper);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.TOOL_CALL_ARGS_DELTA);
        assertThat(events.get(0).index()).isZero();
    }

    @Test
    void aFinishReasonChunkProducesAFinishEvent() {
        String chunk = "{\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}";

        var events = OpenAiStreamingLlmProvider.parseChunk(chunk, objectMapper);

        assertThat(events).extracting(OpenAiStreamingLlmProvider.ParsedEvent::kind)
                .contains(OpenAiStreamingLlmProvider.ParsedEvent.Kind.FINISH);
    }

    @Test
    void aUsageOnlyTrailerChunkProducesAUsageEvent() {
        String chunk = "{\"choices\":[],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":7,\"total_tokens\":19}}";

        var events = OpenAiStreamingLlmProvider.parseChunk(chunk, objectMapper);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.USAGE);
        assertThat(events.get(0).inputTokens()).isEqualTo(12);
        assertThat(events.get(0).outputTokens()).isEqualTo(7);
    }

    @Test
    void theLiteralDoneMarkerProducesADoneEvent() {
        var events = OpenAiStreamingLlmProvider.parseChunk("[DONE]", objectMapper);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).kind()).isEqualTo(OpenAiStreamingLlmProvider.ParsedEvent.Kind.DONE);
    }

    @Test
    void malformedJsonProducesNoEventsRatherThanThrowing() {
        assertThat(OpenAiStreamingLlmProvider.parseChunk("not json", objectMapper)).isEmpty();
    }

    @Test
    void anEmptyChoicesArrayWithNoUsageProducesNoEvents() {
        assertThat(OpenAiStreamingLlmProvider.parseChunk("{\"choices\":[]}", objectMapper)).isEmpty();
    }
}
