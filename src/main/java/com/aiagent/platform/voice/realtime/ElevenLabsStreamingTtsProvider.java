package com.aiagent.platform.voice.realtime;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real-time streaming text-to-speech via ElevenLabs' WebSocket "stream-input" API -- the concrete,
 * "one practical provider" this phase ships for TTS (see {@code DeepgramStreamingSttProvider}'s
 * identical scoping note for STT). Requests {@code output_format=ulaw_8000} so the audio ElevenLabs
 * returns is already in this application's chosen wire codec (see {@code
 * TwilioMediaStreamTransport}'s Javadoc) -- no transcoding step needed between TTS output and the
 * Twilio Media Stream.
 *
 * <p>{@link #ELEVENLABS_API_KEY}/voice id are never required to start the app -- {@link
 * #isConfigured()} gates every use, exactly like every other optional external integration in
 * this codebase.
 */
@Component
public class ElevenLabsStreamingTtsProvider implements StreamingTextToSpeechProvider {

    private static final Logger log = LoggerFactory.getLogger(ElevenLabsStreamingTtsProvider.class);
    private static final String DEFAULT_BASE_URL = "wss://api.elevenlabs.io/v1/text-to-speech";

    private final String apiKey;
    private final String baseUrl;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public ElevenLabsStreamingTtsProvider(
            @Value("${ELEVENLABS_API_KEY:}") String apiKey,
            @Value("${app.voice.tts.elevenlabs-base-url:" + DEFAULT_BASE_URL + "}") String baseUrl,
            ObjectMapper objectMapper) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public StreamingTtsSession startSession(String voiceId, String language, TtsAudioListener listener) {
        if (!isConfigured()) {
            listener.onError(new IllegalStateException("Streaming text-to-speech is not configured"));
            return new NoopTtsSession();
        }
        String effectiveVoiceId = voiceId == null || voiceId.isBlank() ? "21m00Tcm4TlvDq8ikWAM" : voiceId;
        URI uri = URI.create(baseUrl + "/" + effectiveVoiceId + "/stream-input?output_format=ulaw_8000");
        CompletableFuture<WebSocket> future = httpClient.newWebSocketBuilder().buildAsync(uri, new ElevenLabsWebSocketListener(listener, objectMapper));
        ElevenLabsTtsSession session = new ElevenLabsTtsSession(future, objectMapper);
        future.thenAccept(ws -> session.sendInit(apiKey));
        return session;
    }

    /** Package-visible so the wire-format parsing can be unit-tested directly without opening a real socket. */
    static AudioEvent parseAudioEvent(String json, ObjectMapper objectMapper) {
        try {
            JsonNode root = objectMapper.readTree(json);
            boolean isFinal = root.path("isFinal").asBoolean(false);
            JsonNode audioNode = root.get("audio");
            if (audioNode == null || audioNode.isNull()) {
                return isFinal ? new AudioEvent(null, true) : null;
            }
            byte[] audio = Base64.getDecoder().decode(audioNode.asString());
            return new AudioEvent(audio, isFinal);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    record AudioEvent(byte[] pcmuBytes, boolean isFinal) {
    }

    private static final class ElevenLabsWebSocketListener implements WebSocket.Listener {
        private final TtsAudioListener listener;
        private final ObjectMapper objectMapper;
        private final StringBuilder textBuffer = new StringBuilder();
        private long sequence = 0;

        private ElevenLabsWebSocketListener(TtsAudioListener listener, ObjectMapper objectMapper) {
            this.listener = listener;
            this.objectMapper = objectMapper;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            textBuffer.append(data);
            webSocket.request(1);
            if (!last) {
                return null;
            }
            String message = textBuffer.toString();
            textBuffer.setLength(0);
            AudioEvent event = parseAudioEvent(message, objectMapper);
            if (event == null) {
                return null;
            }
            if (event.pcmuBytes() != null && event.pcmuBytes().length > 0) {
                listener.onAudioChunk(new AudioFrame(event.pcmuBytes(), sequence++));
            }
            if (event.isFinal()) {
                listener.onComplete();
            }
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            log.warn("ElevenLabs streaming TTS connection error", error);
            listener.onError(error);
        }
    }

    private static final class ElevenLabsTtsSession implements StreamingTtsSession {
        private final CompletableFuture<WebSocket> webSocketFuture;
        private final ObjectMapper objectMapper;
        private volatile boolean cancelled = false;

        private ElevenLabsTtsSession(CompletableFuture<WebSocket> webSocketFuture, ObjectMapper objectMapper) {
            this.webSocketFuture = webSocketFuture;
            this.objectMapper = objectMapper;
        }

        void sendInit(String apiKey) {
            sendJson(Map.of("text", " ", "xi_api_key", apiKey));
        }

        @Override
        public void sendText(String textChunk) {
            if (cancelled || textChunk == null || textChunk.isBlank()) {
                return;
            }
            sendJson(Map.of("text", textChunk + " "));
        }

        @Override
        public void endInput() {
            if (cancelled) {
                return;
            }
            sendJson(Map.of("text", ""));
        }

        @Override
        public void cancel() {
            if (cancelled) {
                return;
            }
            cancelled = true;
            webSocketFuture.thenAccept(ws -> ws.sendClose(WebSocket.NORMAL_CLOSURE, "interrupted"));
        }

        private void sendJson(Map<String, Object> payload) {
            if (cancelled) {
                return;
            }
            webSocketFuture.thenAccept(ws -> ws.sendText(objectMapper.writeValueAsString(payload), true));
        }
    }

    private static final class NoopTtsSession implements StreamingTtsSession {
        @Override
        public void sendText(String textChunk) {
        }

        @Override
        public void endInput() {
        }

        @Override
        public void cancel() {
        }
    }
}
