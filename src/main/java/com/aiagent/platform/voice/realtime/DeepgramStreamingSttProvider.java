package com.aiagent.platform.voice.realtime;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real-time streaming speech-to-text via Deepgram's WebSocket "listen" API -- the concrete,
 * "one practical provider" this phase ships (see the phase's own "do not implement every speech
 * vendor" scoping note, mirroring V1's identical choice to ship exactly one telephony provider).
 * Uses the JDK's built-in {@link java.net.http.HttpClient} WebSocket support -- no new HTTP
 * client dependency.
 *
 * <p>Audio is sent as raw binary frames in this application's chosen wire codec (8kHz mu-law --
 * see {@code TwilioMediaStreamTransport}'s Javadoc), matched by the {@code encoding=mulaw&
 * sample_rate=8000} query parameters on the connect URL so Deepgram needs no separate transcoding
 * either. {@code interim_results=true} is what makes Deepgram deliver partial transcripts as the
 * caller is still speaking, not only once they stop.
 *
 * <p>{@link #DEEPGRAM_API_KEY} is never required to start the app -- {@link #isConfigured()}
 * gates every use, exactly like {@code TwilioApiClient}'s identical convention.
 */
@Component
public class DeepgramStreamingSttProvider implements StreamingSpeechToTextProvider {

    private static final Logger log = LoggerFactory.getLogger(DeepgramStreamingSttProvider.class);
    private static final String DEFAULT_BASE_URL = "wss://api.deepgram.com/v1/listen";

    private final String apiKey;
    private final String baseUrl;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public DeepgramStreamingSttProvider(
            @Value("${DEEPGRAM_API_KEY:}") String apiKey,
            @Value("${app.voice.stt.deepgram-base-url:" + DEFAULT_BASE_URL + "}") String baseUrl,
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
    public StreamingSttSession startSession(SttListener listener) {
        if (!isConfigured()) {
            listener.onError(new IllegalStateException("Streaming speech-to-text is not configured"));
            return new NoopSttSession();
        }
        URI uri = URI.create(baseUrl + "?encoding=mulaw&sample_rate=8000&channels=1&interim_results=true&punctuate=true");
        CompletableFuture<WebSocket> future = httpClient.newWebSocketBuilder()
                .header("Authorization", "Token " + apiKey)
                .buildAsync(uri, new DeepgramWebSocketListener(listener, objectMapper));
        return new DeepgramSttSession(future);
    }

    /** Package-visible so the wire-format parsing can be unit-tested directly without opening a real socket -- mirrors {@code AnthropicLlmProvider#normalize}'s identical testing seam. */
    static TranscriptEvent parseTranscriptEvent(String json, ObjectMapper objectMapper) {
        try {
            JsonNode root = objectMapper.readTree(json);
            JsonNode channel = root.get("channel");
            if (channel == null) {
                return null; // Metadata/UtteranceEnd/other non-transcript event -- ignored
            }
            JsonNode alternatives = channel.get("alternatives");
            if (alternatives == null || !alternatives.isArray() || alternatives.isEmpty()) {
                return null;
            }
            String transcript = alternatives.get(0).path("transcript").asString("");
            boolean isFinal = root.path("is_final").asBoolean(false);
            if (transcript.isBlank()) {
                return null;
            }
            return new TranscriptEvent(transcript, isFinal);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    record TranscriptEvent(String transcript, boolean isFinal) {
    }

    private static final class DeepgramWebSocketListener implements WebSocket.Listener {
        private final SttListener listener;
        private final ObjectMapper objectMapper;
        private final StringBuilder textBuffer = new StringBuilder();

        private DeepgramWebSocketListener(SttListener listener, ObjectMapper objectMapper) {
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
            TranscriptEvent event = parseTranscriptEvent(message, objectMapper);
            if (event != null) {
                if (event.isFinal()) {
                    listener.onFinalTranscript(event.transcript());
                } else {
                    listener.onPartialTranscript(event.transcript());
                }
            }
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            log.warn("Deepgram streaming STT connection error", error);
            listener.onError(error);
        }
    }

    private static final class DeepgramSttSession implements StreamingSttSession {
        private final CompletableFuture<WebSocket> webSocketFuture;
        private volatile boolean stopped = false;

        private DeepgramSttSession(CompletableFuture<WebSocket> webSocketFuture) {
            this.webSocketFuture = webSocketFuture;
        }

        @Override
        public void sendAudioChunk(AudioFrame frame) {
            if (stopped) {
                return;
            }
            webSocketFuture.thenAccept(ws -> ws.sendBinary(ByteBuffer.wrap(frame.pcmuBytes()), true));
        }

        @Override
        public void stop() {
            if (stopped) {
                return;
            }
            stopped = true;
            webSocketFuture.thenAccept(ws -> {
                ws.sendText("{\"type\":\"CloseStream\"}", true);
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "call ended");
            });
        }
    }

    private static final class NoopSttSession implements StreamingSttSession {
        @Override
        public void sendAudioChunk(AudioFrame frame) {
        }

        @Override
        public void stop() {
        }
    }
}
