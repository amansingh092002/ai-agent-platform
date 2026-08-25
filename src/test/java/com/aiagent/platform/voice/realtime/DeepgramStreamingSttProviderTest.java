package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Covers Deepgram's wire-format parsing in isolation -- no real socket ever opened, per the phase's "deterministic local fakes" testing requirement. */
class DeepgramStreamingSttProviderTest {

    private final tools.jackson.databind.ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void aFinalTranscriptEventIsParsedAsFinal() {
        String json = """
                {"is_final":true,"channel":{"alternatives":[{"transcript":"book an appointment"}]}}
                """;
        var event = DeepgramStreamingSttProvider.parseTranscriptEvent(json, objectMapper);

        assertThat(event).isNotNull();
        assertThat(event.transcript()).isEqualTo("book an appointment");
        assertThat(event.isFinal()).isTrue();
    }

    @Test
    void anInterimTranscriptEventIsParsedAsNotFinal() {
        String json = """
                {"is_final":false,"channel":{"alternatives":[{"transcript":"book an"}]}}
                """;
        var event = DeepgramStreamingSttProvider.parseTranscriptEvent(json, objectMapper);

        assertThat(event).isNotNull();
        assertThat(event.isFinal()).isFalse();
    }

    @Test
    void aMetadataEventWithNoChannelIsIgnored() {
        String json = """
                {"type":"Metadata","request_id":"abc"}
                """;

        assertThat(DeepgramStreamingSttProvider.parseTranscriptEvent(json, objectMapper)).isNull();
    }

    @Test
    void anEmptyTranscriptIsIgnoredEvenIfMarkedFinal() {
        String json = """
                {"is_final":true,"channel":{"alternatives":[{"transcript":""}]}}
                """;

        assertThat(DeepgramStreamingSttProvider.parseTranscriptEvent(json, objectMapper)).isNull();
    }

    @Test
    void malformedJsonIsIgnoredRatherThanThrowing() {
        assertThat(DeepgramStreamingSttProvider.parseTranscriptEvent("not json at all", objectMapper)).isNull();
    }
}
