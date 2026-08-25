package com.aiagent.platform.voice.realtime;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

/**
 * Twilio's own Media Streams wire protocol, and nowhere else -- see {@link
 * RealtimeAudioTransport}'s Javadoc for why everything above this class only ever deals in {@link
 * AudioFrame}s. Twilio's outbound (server-to-Twilio) message shapes used here:
 *
 * <pre>{@code
 * {"event":"media","streamSid":"...","media":{"payload":"<base64 8kHz mu-law>"}}
 * {"event":"mark","streamSid":"...","mark":{"name":"..."}}
 * {"event":"clear","streamSid":"..."}
 * }</pre>
 *
 * {@code clear} is Twilio's own documented barge-in primitive -- it discards every frame Twilio
 * has buffered but not yet played over the phone line, without closing the media stream itself.
 */
public class TwilioMediaStreamTransport implements RealtimeAudioTransport {

    private static final Logger log = LoggerFactory.getLogger(TwilioMediaStreamTransport.class);

    private final WebSocketSession session;
    private final String streamSid;
    private final ObjectMapper objectMapper;

    public TwilioMediaStreamTransport(WebSocketSession session, String streamSid, ObjectMapper objectMapper) {
        this.session = session;
        this.streamSid = streamSid;
        this.objectMapper = objectMapper;
    }

    @Override
    public void sendAudio(AudioFrame frame) {
        Map<String, Object> media = new LinkedHashMap<>();
        media.put("payload", Base64.getEncoder().encodeToString(frame.pcmuBytes()));
        send(envelope("media", Map.of("media", media)));
    }

    @Override
    public void sendMark(String markName) {
        send(envelope("mark", Map.of("mark", Map.of("name", markName))));
    }

    @Override
    public void clearQueuedAudio() {
        send(envelope("clear", Map.of()));
    }

    @Override
    public void close() {
        try {
            if (session.isOpen()) {
                session.close();
            }
        } catch (Exception ex) {
            log.debug("Error closing realtime voice WebSocket session -- already closing/closed", ex);
        }
    }

    @Override
    public boolean isOpen() {
        return session.isOpen();
    }

    private Map<String, Object> envelope(String event, Map<String, Object> extra) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event", event);
        envelope.put("streamSid", streamSid);
        envelope.putAll(extra);
        return envelope;
    }

    private void send(Map<String, Object> payload) {
        if (!session.isOpen()) {
            return;
        }
        try {
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(payload)));
        } catch (Exception ex) {
            // A write failing because the caller just hung up is an ordinary, expected race --
            // never surfaced as an exception to orchestration logic (see the interface Javadoc).
            log.debug("Failed to send realtime voice audio frame -- session likely closing", ex);
        }
    }
}
