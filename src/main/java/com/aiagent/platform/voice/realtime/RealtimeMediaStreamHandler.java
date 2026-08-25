package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.voice.OrganizationVoiceConnectionRepository;
import com.aiagent.platform.voice.VoiceSession;
import com.aiagent.platform.voice.VoiceSessionRepository;
import com.aiagent.platform.voice.VoiceSessionService;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The ONLY class in this application that understands Twilio Media Streams' JSON wire protocol --
 * mirrors {@code VoiceWebhookController}'s "thin, provider-specific, zero business logic" role for
 * the synchronous V1 flow. Every event is translated into a provider-neutral call into {@link
 * RealtimeVoiceOrchestrator}, which only ever sees {@link AudioFrame}s and {@link
 * RealtimeAudioTransport} -- never this class's JSON.
 *
 * <p><strong>Security (see the phase's explicit "unknown stream ID / stream session mismatch"
 * requirement):</strong> the WebSocket handshake itself is signature-verified by {@code
 * TwilioMediaStreamHandshakeInterceptor} before this handler ever sees a connection. On top of
 * that, the {@code start} event's {@code customParameters.streamToken} -- a random token minted
 * by {@code VoiceSessionService} and handed to Twilio only inside the TwiML {@code <Stream>}
 * verb's own {@code <Parameter>} -- is required to exactly match a real, existing {@link
 * VoiceSession} row before anything else on the connection is trusted; and that session's own
 * {@code externalCallId} must match the event's {@code callSid}, exactly like V1's {@code
 * handleGather} CallSid cross-check. Either mismatch closes the connection immediately with no
 * further processing.
 */
@Component
public class RealtimeMediaStreamHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(RealtimeMediaStreamHandler.class);

    private final VoiceSessionRepository voiceSessionRepository;
    private final VoiceSessionService voiceSessionService;
    private final OrganizationVoiceConnectionRepository connectionRepository;
    private final RealtimeSessionRegistry sessionRegistry;
    private final RealtimeVoiceOrchestrator orchestrator;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, AtomicLong> inboundSequenceByWebSocketId = new ConcurrentHashMap<>();

    public RealtimeMediaStreamHandler(
            VoiceSessionRepository voiceSessionRepository,
            VoiceSessionService voiceSessionService,
            OrganizationVoiceConnectionRepository connectionRepository,
            RealtimeSessionRegistry sessionRegistry,
            RealtimeVoiceOrchestrator orchestrator,
            ObjectMapper objectMapper) {
        this.voiceSessionRepository = voiceSessionRepository;
        this.voiceSessionService = voiceSessionService;
        this.connectionRepository = connectionRepository;
        this.sessionRegistry = sessionRegistry;
        this.orchestrator = orchestrator;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (RuntimeException ex) {
            log.warn("Discarding malformed realtime voice media-stream message");
            return;
        }
        String event = root.path("event").asString("");
        switch (event) {
            case "start" -> handleStart(session, root.path("start"));
            case "media" -> handleMedia(session, root.path("media"));
            case "stop" -> handleStop(session);
            default -> { } // "connected"/"mark" -- nothing to do
        }
    }

    private void handleStart(WebSocketSession session, JsonNode start) {
        String streamSid = textOrNull(start, "streamSid");
        String callSid = textOrNull(start, "callSid");
        String streamToken = textOrNull(start.path("customParameters"), "streamToken");
        if (streamSid == null || callSid == null || streamToken == null) {
            log.warn("Realtime voice media-stream start event missing required fields -- closing");
            closePolicyViolation(session);
            return;
        }

        Optional<VoiceSession> maybeSession = voiceSessionRepository.findByStreamToken(streamToken);
        if (maybeSession.isEmpty()) {
            log.warn("Realtime voice media-stream start event presented an unknown stream token -- closing");
            closePolicyViolation(session);
            return;
        }
        VoiceSession voiceSession = maybeSession.get();
        // A callSid that does not match the session the streamToken claims to belong to is
        // exactly what a forged/replayed connection would look like -- never trusted, mirroring
        // VoiceWebhookService#handleGather's identical CallSid cross-check.
        if (!callSid.equals(voiceSession.getExternalCallId())) {
            log.warn("Realtime voice media-stream callSid did not match its session -- closing");
            closePolicyViolation(session);
            return;
        }

        voiceSessionService.setMediaStreamSid(voiceSession.getId(), streamSid);
        RealtimeAudioTransport transport = new TwilioMediaStreamTransport(session, streamSid, objectMapper);
        RealtimeSessionContext context = new RealtimeSessionContext(
                voiceSession.getId(), voiceSession.getOrganizationId(), voiceSession.getAgentId(), callSid, transport);
        context.setConversationId(voiceSession.getConversationId());
        connectionRepository.findByOrganizationId(voiceSession.getOrganizationId())
                .ifPresent(connection -> context.setTransferPhoneNumber(connection.getTransferPhoneNumber()));

        sessionRegistry.register(session.getId(), context);
        inboundSequenceByWebSocketId.put(session.getId(), new AtomicLong(0));
        orchestrator.onStreamStarted(context);
    }

    private void handleMedia(WebSocketSession session, JsonNode media) {
        String payload = textOrNull(media, "payload");
        if (payload == null) {
            return;
        }
        sessionRegistry.find(session.getId()).ifPresent(context -> {
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(payload);
            } catch (IllegalArgumentException ex) {
                return;
            }
            long sequence = inboundSequenceByWebSocketId
                    .computeIfAbsent(session.getId(), id -> new AtomicLong(0))
                    .incrementAndGet();
            orchestrator.onAudioFrame(context, new AudioFrame(bytes, sequence));
        });
    }

    private void handleStop(WebSocketSession session) {
        endSession(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        endSession(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("Realtime voice media-stream transport error", exception);
        endSession(session);
    }

    private void endSession(WebSocketSession session) {
        sessionRegistry.find(session.getId()).ifPresent(orchestrator::onStreamStopped);
        sessionRegistry.remove(session.getId());
        inboundSequenceByWebSocketId.remove(session.getId());
    }

    private void closePolicyViolation(WebSocketSession session) {
        try {
            session.close(CloseStatus.POLICY_VIOLATION);
        } catch (Exception ex) {
            log.debug("Error closing an already-invalid realtime voice media-stream connection", ex);
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
