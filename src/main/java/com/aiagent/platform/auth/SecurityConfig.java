package com.aiagent.platform.auth;

import com.aiagent.platform.common.web.ApiError;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.ratelimit.RateLimitFilter;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

/** Stateless bearer-token API security: no sessions, no CSRF, JWT filter ahead of the standard chain. */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_ENDPOINTS = {
        "/api/auth/register",
        "/api/auth/login",
        "/api/auth/refresh",
        "/api/auth/forgot-password",
        "/api/auth/reset-password",
        // Phase R1.1: the invitation token itself IS the authorization -- an invited client has
        // no account (and therefore no JWT) until this call succeeds.
        "/api/auth/invitations/accept"
    };

    /**
     * Deliberately a single, narrowly-scoped path+method pair -- NOT a generic
     * {@code /api/public/**} allow-list. Only the public chat endpoint is unauthenticated;
     * any future {@code /api/public/**} addition must be added here explicitly, one at a time.
     */
    private static final String PUBLIC_CHAT_ENDPOINT = "/api/public/agents/*/chat";

    /**
     * The embeddable widget's own public surface -- same "one explicit path/method pair at a
     * time" convention as {@link #PUBLIC_CHAT_ENDPOINT}. See {@code
     * com.aiagent.platform.widget.PublicWidgetController}.
     */
    private static final String PUBLIC_WIDGET_CONFIG_ENDPOINT = "/api/public/widgets/*/config";

    private static final String PUBLIC_WIDGET_CHAT_ENDPOINT = "/api/public/widgets/*/chat";

    /**
     * Google redirects the customer's browser here directly after OAuth consent -- no JWT is
     * available on this request, so it must be public. See {@code
     * com.aiagent.platform.calendar.GoogleOAuthCallbackController}; authorization/tenant
     * resolution for this flow comes entirely from server-side {@code OAuthState}, never from
     * this request itself.
     */
    private static final String PUBLIC_GOOGLE_CALENDAR_CALLBACK_ENDPOINT = "/api/public/integrations/google-calendar/callback";

    /**
     * HubSpot redirects the customer's browser here directly after OAuth consent -- same
     * reasoning as {@link #PUBLIC_GOOGLE_CALENDAR_CALLBACK_ENDPOINT}. See {@code
     * com.aiagent.platform.crm.HubSpotOAuthCallbackController}.
     */
    private static final String PUBLIC_HUBSPOT_CALLBACK_ENDPOINT = "/api/public/integrations/hubspot/callback";

    /**
     * Meta redirects the customer's browser here directly after Instagram OAuth consent -- same
     * reasoning as {@link #PUBLIC_GOOGLE_CALENDAR_CALLBACK_ENDPOINT}/{@link
     * #PUBLIC_HUBSPOT_CALLBACK_ENDPOINT} (a classic server-redirect OAuth flow, unlike WhatsApp's
     * Embedded Signup popup -- see {@code InstagramOAuthService}'s Javadoc for why Instagram uses
     * this pattern instead). See {@code com.aiagent.platform.instagram.InstagramOAuthCallbackController}.
     */
    private static final String PUBLIC_INSTAGRAM_OAUTH_CALLBACK_ENDPOINT = "/api/public/integrations/instagram/callback";

    /**
     * Stripe's servers call this directly -- no JWT is available on this request, so it must be
     * public. Never unverified: {@code StripeWebhookService} rejects any payload whose {@code
     * Stripe-Signature} header doesn't verify against {@code STRIPE_WEBHOOK_SECRET} before it is
     * ever parsed for content -- see {@code StripeWebhookController}'s Javadoc.
     */
    private static final String PUBLIC_STRIPE_WEBHOOK_ENDPOINT = "/api/public/stripe/webhook";

    /**
     * Meta's servers call both of these directly -- no JWT is available on either request, so
     * both must be public. The GET variant is Meta's one-time subscription verification
     * handshake; the POST variant is every actual inbound event delivery. Neither is unverified:
     * {@code WhatsAppWebhookService} rejects the GET unless {@code hub.verify_token} matches
     * {@code META_WHATSAPP_VERIFY_TOKEN}, and rejects the POST unless its {@code
     * X-Hub-Signature-256} header verifies against {@code META_WHATSAPP_APP_SECRET} -- see {@code
     * WhatsAppWebhookController}'s Javadoc.
     */
    private static final String PUBLIC_WHATSAPP_WEBHOOK_ENDPOINT = "/api/public/whatsapp/webhook";

    /**
     * Twilio's servers call every one of these directly -- no JWT is available, so all must be
     * public. Never unverified: {@code VoiceWebhookService} rejects any request whose {@code
     * X-Twilio-Signature} header doesn't verify against {@code TWILIO_AUTH_TOKEN} before trusting
     * anything in it -- see {@code VoiceWebhookController}'s Javadoc.
     */
    private static final String PUBLIC_VOICE_WEBHOOK_ENDPOINT = "/api/public/voice/*";

    /**
     * Meta's servers call both of these directly -- no JWT is available on either request, so
     * both must be public. Same verification/signature mechanism as {@link
     * #PUBLIC_WHATSAPP_WEBHOOK_ENDPOINT} (they share the same underlying Meta webhooks
     * infrastructure) -- see {@code InstagramWebhookController}'s Javadoc.
     */
    private static final String PUBLIC_INSTAGRAM_WEBHOOK_ENDPOINT = "/api/public/instagram/webhook";

    /**
     * Phase Q: the generic external lead intake endpoint (sections 18/19) -- necessarily public
     * at the Spring Security layer since an external platform has no JWT for this application,
     * but never unverified: {@code LeadIntakeService#intake} requires a valid {@code
     * Authorization: Bearer <key>} matching an enabled {@code LeadIntakeCredential}'s digest
     * before trusting anything in the request body, and that credential -- never the request
     * itself -- is the only thing that determines which organization/agent a lead belongs to.
     */
    private static final String PUBLIC_LEAD_INTAKE_ENDPOINT = "/api/public/lead-intake";

    /**
     * Only the health group (which includes the {@code /liveness}/{@code /readiness} probe
     * sub-paths -- see {@code management.endpoint.health.probes.enabled} in application.yaml) is
     * ever reachable without a JWT. Every other actuator endpoint -- even one enabled here in the
     * future via {@code management.endpoints.web.exposure.include} -- stays behind
     * {@code anyRequest().authenticated()} below by default; a new actuator endpoint being
     * publicly readable is never an accident of forgetting to lock it down.
     */
    private static final String ACTUATOR_HEALTH_ENDPOINT = "/actuator/health/**";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Enables the browser-facing dashboard frontend (a separate origin/port, e.g. Vite's dev
     * server) to call this API at all -- with no CORS policy, every cross-origin request is
     * blocked by the browser before it ever reaches a controller, regardless of the JWT bearer
     * token being valid. Origins are read from {@code app.cors.allowed-origins} (comma-separated,
     * environment-configurable), never hardcoded, and validated eagerly below so a misconfigured
     * value fails application startup instead of silently becoming an open or broken CORS policy.
     * {@code allowCredentials} stays {@code false}: this API is authenticated via an {@code
     * Authorization} bearer header, never cookies, so credentialed CORS is never needed and
     * leaving it off is the safer default.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") List<String> allowedOrigins,
            @Value("${app.cors.preflight-max-age-seconds:3600}") long preflightMaxAgeSeconds) {
        allowedOrigins.forEach(SecurityConfig::validateOrigin);

        CorsConfiguration dashboardConfiguration = new CorsConfiguration();
        dashboardConfiguration.setAllowedOrigins(allowedOrigins);
        dashboardConfiguration.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
        dashboardConfiguration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        dashboardConfiguration.setAllowCredentials(false);
        // How long a browser may cache a preflight (OPTIONS) response before repeating it --
        // reduces preflight round-trips for repeat requests without weakening the policy itself
        // (the browser still re-validates against this exact configuration once it expires).
        dashboardConfiguration.setMaxAge(preflightMaxAgeSeconds);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Registered BEFORE the general "/api/**" pattern below: this is the more specific
        // match for anything under /api/public/widgets/**, and must win over it.
        source.registerCorsConfiguration("/api/public/widgets/**", publicWidgetCorsConfiguration(preflightMaxAgeSeconds));
        source.registerCorsConfiguration("/api/**", dashboardConfiguration);
        return source;
    }

    /**
     * A deliberately separate, more permissive CORS policy for the embeddable widget's public
     * API only -- {@code app.cors.allowed-origins} (validated, wildcard-rejected, above) governs
     * the authenticated dashboard's origin exclusively and is untouched by this. An embeddable
     * widget is, by its entire purpose, meant to run on arbitrary third-party websites whose
     * domains this platform cannot know in advance, so {@code allowedOriginPatterns("*")} here
     * is intentional, not an oversight -- it is safe specifically because {@code
     * allowCredentials} stays {@code false} (this surface has no cookies, no JWT, no session; it
     * serves only public widget configuration and runs unauthenticated chat requests scoped to
     * one widget) and because it returns nothing organization-private (see {@code
     * PublicWidgetConfigResponse}). Per-widget domain restriction, where an owner wants it, is
     * enforced separately and server-side in {@code PublicWidgetService} against the actual
     * {@code Origin} header -- CORS preflight approval alone is not a security boundary (a
     * non-browser client never sends a preflight at all), so that check cannot live here.
     */
    private static CorsConfiguration publicWidgetCorsConfiguration(long preflightMaxAgeSeconds) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of("*"));
        configuration.setAllowedMethods(List.of("GET", "POST", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Content-Type"));
        configuration.setAllowCredentials(false);
        configuration.setMaxAge(preflightMaxAgeSeconds);
        return configuration;
    }

    /**
     * Fails application startup on a CORS origin that would either be a security hole ({@code
     * *}, which combined with any future {@code allowCredentials=true} would allow any site to
     * call this API with a browser session) or that Spring's CORS matcher would silently never
     * match at request time (anything not a bare {@code scheme://host[:port]} -- a trailing
     * slash, a path, a query string, credentials in the URL, or an unparsable value), which would
     * otherwise surface only much later as "the frontend mysteriously can't call the API."
     */
    private static void validateOrigin(String origin) {
        String trimmed = origin == null ? "" : origin.trim();
        if (trimmed.equals("*")) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins must not contain \"*\" -- list explicit origins instead");
        }
        if (trimmed.isEmpty()) {
            throw new IllegalStateException("app.cors.allowed-origins must not contain a blank origin");
        }

        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new IllegalStateException("app.cors.allowed-origins contains a malformed origin: " + origin, ex);
        }

        boolean validScheme = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
        boolean hasHost = uri.getHost() != null && !uri.getHost().isBlank();
        boolean hasNoExtraComponents = (uri.getRawPath() == null || uri.getRawPath().isEmpty())
                && uri.getRawQuery() == null
                && uri.getRawFragment() == null
                && uri.getRawUserInfo() == null;

        if (!validScheme || !hasHost || !hasNoExtraComponents) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins contains an invalid origin (expected exactly scheme://host[:port]): "
                            + origin);
        }
    }

    @Bean
    public AuthenticationProvider authenticationProvider(
            CustomUserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationProvider authenticationProvider) {
        return new ProviderManager(authenticationProvider);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            RateLimitFilter rateLimitFilter,
            ObjectMapper objectMapper)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_CHAT_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_WIDGET_CONFIG_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_WIDGET_CHAT_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_GOOGLE_CALENDAR_CALLBACK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_HUBSPOT_CALLBACK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_STRIPE_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_WHATSAPP_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_WHATSAPP_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_INSTAGRAM_OAUTH_CALLBACK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_INSTAGRAM_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_INSTAGRAM_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_LEAD_INTAKE_ENDPOINT).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_VOICE_WEBHOOK_ENDPOINT).permitAll()
                        // Real-Time Voice V2's Twilio Media Stream WebSocket handshake is a GET
                        // (Upgrade) request -- never unverified: TwilioMediaStreamHandshakeInterceptor
                        // rejects it before the WebSocket handler is ever reached unless it carries a
                        // valid X-Twilio-Signature (see that class's Javadoc).
                        .requestMatchers(HttpMethod.GET, PUBLIC_VOICE_WEBHOOK_ENDPOINT).permitAll()
                        .requestMatchers(ACTUATOR_HEALTH_ENDPOINT).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint((request, response, authException) ->
                                writeApiError(response, objectMapper, HttpStatus.UNAUTHORIZED, "Unauthorized"))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeApiError(response, objectMapper, HttpStatus.FORBIDDEN, "Access is denied")))
                // jwtAuthenticationFilter must be registered (anchored to the well-known
                // UsernamePasswordAuthenticationFilter) BEFORE rateLimitFilter can be positioned
                // relative to it -- Spring Security resolves each addFilterBefore/After call as
                // it's processed, so referencing JwtAuthenticationFilter.class as an anchor
                // before its own position is registered fails with "does not have a registered
                // order". Once registered, rate limiting runs before JWT authentication -- a
                // request that's about to be rejected for exceeding a limit never needs its
                // (possibly absent) token parsed first. It still runs after Spring Security's own
                // CORS filter (registered above by .cors(...), earlier in the chain by default),
                // so a 429 response still carries the correct CORS headers.
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, JwtAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Same {@link ApiError} shape (and {@code X-Request-Id} propagation, via {@link
     * CorrelationIdFilter}'s MDC entry) as every other error response -- a request rejected by
     * Spring Security itself (missing/invalid JWT, insufficient permission) is never
     * distinguishable from a {@code GlobalExceptionHandler}-produced error by its body shape.
     */
    private static void writeApiError(
            HttpServletResponse response, ObjectMapper objectMapper, HttpStatus status, String message)
            throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError body = new ApiError(
                status.value(), message, null, Instant.now(), MDC.get(CorrelationIdFilter.MDC_KEY));
        response.getWriter().write(objectMapper.writeValueAsString(body));
        response.getWriter().flush();
    }
}
