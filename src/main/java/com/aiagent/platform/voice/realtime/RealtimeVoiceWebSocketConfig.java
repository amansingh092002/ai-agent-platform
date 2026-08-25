package com.aiagent.platform.voice.realtime;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the Twilio Media Stream WebSocket endpoint. Always registered regardless of {@code
 * app.voice.realtime.enabled} -- an unconfigured/disabled realtime setup simply never has any
 * TwiML pointing a caller at this endpoint (see {@code VoiceWebhookService}'s fallback branch) and
 * every connection attempt still fails the handshake signature check in {@link
 * TwilioMediaStreamHandshakeInterceptor} regardless, so there is no unauthenticated surface added
 * by leaving the endpoint mapped.
 */
@Configuration
@EnableWebSocket
public class RealtimeVoiceWebSocketConfig implements WebSocketConfigurer {

    public static final String MEDIA_STREAM_PATH = "/api/public/voice/media-stream";

    private final RealtimeMediaStreamHandler handler;
    private final TwilioMediaStreamHandshakeInterceptor handshakeInterceptor;

    public RealtimeVoiceWebSocketConfig(RealtimeMediaStreamHandler handler, TwilioMediaStreamHandshakeInterceptor handshakeInterceptor) {
        this.handler = handler;
        this.handshakeInterceptor = handshakeInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, MEDIA_STREAM_PATH).addInterceptors(handshakeInterceptor).setAllowedOrigins("*");
    }
}
