package com.aiagent.platform.ratelimit;

import com.aiagent.platform.common.web.ApiError;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * Rate-limits exactly five unauthenticated, abuse-prone endpoints -- login, register,
 * forgot-password, the direct public chat endpoint, and the widget chat endpoint -- by client
 * IP. Every other request, including every authenticated dashboard API, passes straight through
 * untouched: there is no security justification for rate-limiting an endpoint that already
 * requires a valid JWT, so none are.
 *
 * <p>Registered explicitly in {@code SecurityConfig} via {@code addFilterBefore(...,
 * JwtAuthenticationFilter.class)} -- the exact same pattern {@code JwtAuthenticationFilter}
 * itself uses. This runs AFTER Spring Security's CORS filter (registered earlier by {@code
 * .cors(...)}) and BEFORE JWT authentication, so a 429 response still carries the correct CORS
 * headers, and a request that's about to be rejected never wastes effort validating a token
 * first.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final String PUBLIC_CHAT_PATTERN = "/api/public/agents/*/chat";
    private static final String WIDGET_CHAT_PATTERN = "/api/public/widgets/*/chat";
    private static final String WHATSAPP_WEBHOOK_PATTERN = "/api/public/whatsapp/webhook";
    private static final String VOICE_WEBHOOK_PATTERN = "/api/public/voice/*";
    private static final String INSTAGRAM_WEBHOOK_PATTERN = "/api/public/instagram/webhook";

    private final RateLimiter rateLimiter;
    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(RateLimiter rateLimiter, RateLimitProperties properties, ObjectMapper objectMapper) {
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (!properties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitRule rule = resolveRule(request);
        if (rule == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String key = buildKey(rule, request);
        if (rateLimiter.tryAcquire(key, rule.limit(), rule.window())) {
            filterChain.doFilter(request, response);
        } else {
            writeTooManyRequests(response);
        }
    }

    private RateLimitRule resolveRule(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return null;
        }
        // No server.servlet.context-path is configured anywhere in this app, so getRequestURI()
        // is already exactly the path Spring MVC routes controllers on.
        String path = request.getRequestURI();

        if ("/api/auth/login".equals(path)) {
            return toRule("login", properties.getLogin(), false);
        }
        if ("/api/auth/register".equals(path)) {
            return toRule("register", properties.getRegister(), false);
        }
        if ("/api/auth/forgot-password".equals(path)) {
            return toRule("forgot-password", properties.getForgotPassword(), false);
        }
        if (PATH_MATCHER.match(PUBLIC_CHAT_PATTERN, path)) {
            return toRule("public-chat", properties.getPublicChat(), true);
        }
        if (PATH_MATCHER.match(WIDGET_CHAT_PATTERN, path)) {
            // Deliberately reuses the same app.rate-limit.public-chat.* numeric limits as the
            // direct agent-chat endpoint above -- both are anonymous, unauthenticated,
            // LLM-triggering requests with the same abuse profile, so there is no reason to
            // introduce a second pair of tunable limits for what is operationally the same
            // threat. The "widget-chat" rule name keeps its counters entirely separate from
            // "public-chat"'s (different key prefix), and the id extracted below is the widget's
            // publicId, not an agentId -- one widget's abuse never throttles another's visitors.
            return toRule("widget-chat", properties.getPublicChat(), true);
        }
        if (WHATSAPP_WEBHOOK_PATTERN.equals(path)) {
            // Keyed per client IP only (see app.rate-limit.whatsapp-webhook's own comment in
            // application.yaml) -- Meta's payload isn't parsed at this filter layer, so there is
            // no per-tenant id to key on the way public-chat/widget-chat key on agentId/publicId.
            return toRule("whatsapp-webhook", properties.getWhatsappWebhook(), false);
        }
        if (PATH_MATCHER.match(VOICE_WEBHOOK_PATTERN, path)) {
            // Same reasoning as whatsapp-webhook -- keyed per client IP only (Twilio's own IPs),
            // covers every /api/public/voice/* endpoint (incoming/gather/status/outbound-connected).
            return toRule("voice-webhook", properties.getVoiceWebhook(), false);
        }
        if (INSTAGRAM_WEBHOOK_PATTERN.equals(path)) {
            // Same reasoning as whatsapp-webhook -- keyed per client IP only (Meta's own IPs).
            return toRule("instagram-webhook", properties.getInstagramWebhook(), false);
        }
        return null;
    }

    private RateLimitRule toRule(String name, RateLimitProperties.Limit limit, boolean keyIncludesAgentId) {
        return new RateLimitRule(name, limit.getMaxRequests(), limit.windowDuration(), keyIncludesAgentId);
    }

    private String buildKey(RateLimitRule rule, HttpServletRequest request) {
        String clientIp = resolveClientIp(request);
        if (rule.keyIncludesAgentId()) {
            // Keeps one abused/spammed agent's (or widget's) traffic from throttling every other
            // agent/widget's legitimate visitors who happen to share the same IP (e.g. an office
            // NAT).
            return rule.name() + ':' + clientIp + ':' + extractIdFromChatPath(request.getRequestURI());
        }
        return rule.name() + ':' + clientIp;
    }

    /**
     * Both matched path shapes -- {@code /api/public/agents/{agentId}/chat} and {@code
     * /api/public/widgets/{publicId}/chat} -- put their id in the same position: the 4th
     * non-empty segment. Purely positional, so this works unchanged for either.
     */
    private String extractIdFromChatPath(String path) {
        String[] segments = path.split("/");
        return segments.length >= 5 ? segments[4] : "unknown";
    }

    /** Prefers the client's real address from X-Forwarded-For (set by any reverse proxy/load balancer this app runs behind) over the direct TCP peer, which would otherwise always be the proxy itself. */
    private String resolveClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private void writeTooManyRequests(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError body = new ApiError(
                HttpStatus.TOO_MANY_REQUESTS.value(),
                "Too many requests. Please try again later.",
                "RATE_LIMIT_EXCEEDED",
                Instant.now(),
                MDC.get(CorrelationIdFilter.MDC_KEY));
        response.getWriter().write(objectMapper.writeValueAsString(body));
        response.getWriter().flush();
    }
}
