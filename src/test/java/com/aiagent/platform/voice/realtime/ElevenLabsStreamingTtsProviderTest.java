package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Covers ElevenLabs' wire-format parsing in isolation -- no real socket ever opened. */
class ElevenLabsStreamingTtsProviderTest {

    private final tools.jackson.databind.ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void anAudioChunkEventIsDecodedFromBase64() {
        String base64 = Base64.getEncoder().encodeToString(new byte[] {1, 2, 3, 4});
        String json = "{\"audio\":\"" + base64 + "\",\"isFinal\":false}";

        var event = ElevenLabsStreamingTtsProvider.parseAudioEvent(json, objectMapper);

        assertThat(event).isNotNull();
        assertThat(event.pcmuBytes()).containsExactly(1, 2, 3, 4);
        assertThat(event.isFinal()).isFalse();
    }

    @Test
    void aFinalEventWithNoAudioIsStillRecognizedAsFinal() {
        String json = "{\"audio\":null,\"isFinal\":true}";

        var event = ElevenLabsStreamingTtsProvider.parseAudioEvent(json, objectMapper);

        assertThat(event).isNotNull();
        assertThat(event.pcmuBytes()).isNull();
        assertThat(event.isFinal()).isTrue();
    }

    @Test
    void malformedJsonIsIgnoredRatherThanThrowing() {
        assertThat(ElevenLabsStreamingTtsProvider.parseAudioEvent("not json", objectMapper)).isNull();
    }

    @Test
    void malformedBase64IsIgnoredRatherThanThrowing() {
        String json = "{\"audio\":\"not-valid-base64!!!\",\"isFinal\":false}";

        assertThat(ElevenLabsStreamingTtsProvider.parseAudioEvent(json, objectMapper)).isNull();
    }
}
