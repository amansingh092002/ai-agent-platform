package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.voice.TwilioSignatureValidator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Verifies Twilio's {@code X-Twilio-Signature} on the WebSocket upgrade request itself, before
 * this application ever accepts a Media Stream connection -- defense in depth on top of the
 * {@code start} event's stream-token check in {@link RealtimeMediaStreamHandler} (which remains
 * the primary, always-required trust boundary since a signature header is not guaranteed to be
 * forwarded identically by every proxy/load balancer configuration in front of this application).
 * A Media Stream handshake is a plain GET with no form body, so the signature is computed over the
 * exact signed URL with an empty parameter map -- mirrors {@code VoiceWebhookService#verifySignature}.
 */
@Component
public class TwilioMediaStreamHandshakeInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(TwilioMediaStreamHandshakeInterceptor.class);

    private final String authToken;
    private final String webhookBaseUrl;
    private final TwilioSignatureValidator signatureValidator;

    public TwilioMediaStreamHandshakeInterceptor(
            @Value("${TWILIO_AUTH_TOKEN:}") String authToken,
            @Value("${TWILIO_WEBHOOK_BASE_URL:}") String webhookBaseUrl,
            TwilioSignatureValidator signatureValidator) {
        this.authToken = authToken;
        this.webhookBaseUrl = webhookBaseUrl;
        this.signatureValidator = signatureValidator;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        HttpServletRequest httpRequest = servletRequest.getServletRequest();
        String signature = httpRequest.getHeader("X-Twilio-Signature");
        String queryString = httpRequest.getQueryString();
        String fullUrl = webhookBaseUrl + httpRequest.getRequestURI() + (queryString == null || queryString.isBlank() ? "" : "?" + queryString);
        if (!signatureValidator.isValid(authToken, fullUrl, Map.of(), signature)) {
            log.warn("Rejecting realtime voice media-stream handshake -- invalid or missing Twilio signature");
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {
        // Nothing to do -- the connection either proceeded or was already rejected above.
    }
}
