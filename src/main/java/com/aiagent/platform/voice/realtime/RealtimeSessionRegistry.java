package com.aiagent.platform.voice.realtime;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Holds every currently-active {@link RealtimeSessionContext}, keyed by the WebSocket session id
 * (Spring's own {@code WebSocketSession#getId()}) -- a small, in-memory, single-JVM registry,
 * exactly the same pattern as {@code PendingTransferRegistry}. Entries are added when a Twilio
 * Media Stream's {@code start} event is validated and removed the instant the connection closes
 * (see {@code RealtimeMediaStreamHandler}), so this can never grow unbounded or leak a stale
 * session into a later, unrelated call.
 */
@Component
public class RealtimeSessionRegistry {

    private final ConcurrentHashMap<String, RealtimeSessionContext> sessionsByWebSocketId = new ConcurrentHashMap<>();

    public void register(String webSocketSessionId, RealtimeSessionContext context) {
        sessionsByWebSocketId.put(webSocketSessionId, context);
    }

    public Optional<RealtimeSessionContext> find(String webSocketSessionId) {
        return Optional.ofNullable(sessionsByWebSocketId.get(webSocketSessionId));
    }

    public void remove(String webSocketSessionId) {
        sessionsByWebSocketId.remove(webSocketSessionId);
    }

    public int activeSessionCount() {
        return sessionsByWebSocketId.size();
    }
}
