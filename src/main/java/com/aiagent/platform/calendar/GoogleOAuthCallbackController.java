package com.aiagent.platform.calendar;

import java.net.URI;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public, unauthenticated Google OAuth redirect target -- Google sends the customer's browser
 * here directly with no JWT available, so this is a deliberately separate, narrowly-scoped public
 * endpoint (see {@code SecurityConfig}'s explicit one-path-at-a-time public allow-list), distinct
 * from every other Google Calendar endpoint (all under {@code
 * /api/organizations/{organizationId}/calendar/**}, all authenticated).
 *
 * <p>Never trusts {@code state} as anything other than an opaque lookup key into the
 * server-persisted {@link OAuthState} row -- see {@link GoogleOAuthService#handleCallback} for
 * the actual validation (exists, unexpired, single-use, resolves the organization). Always ends
 * in an HTTP redirect back to the dashboard frontend, success or failure, so the customer's
 * browser never sees a bare JSON error for what is fundamentally a browser-navigation flow.
 */
@RestController
public class GoogleOAuthCallbackController {

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthCallbackController.class);

    private final GoogleOAuthService googleOAuthService;
    private final String frontendUrl;

    public GoogleOAuthCallbackController(
            GoogleOAuthService googleOAuthService, @Value("${app.frontend-url}") String frontendUrl) {
        this.googleOAuthService = googleOAuthService;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/api/public/integrations/google-calendar/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error) {
        if (error != null && !error.isBlank()) {
            log.info("Google OAuth callback returned an error error={}", error);
            return redirectTo(genericErrorUrl());
        }
        try {
            UUID organizationId = googleOAuthService.handleCallback(state, code);
            return redirectTo(frontendUrl + "/organizations/" + organizationId + "/settings?googleCalendar=connected");
        } catch (RuntimeException ex) {
            log.warn("Google OAuth callback failed", ex);
            return redirectTo(genericErrorUrl());
        }
    }

    private String genericErrorUrl() {
        return frontendUrl + "/organizations?googleCalendar=error";
    }

    private ResponseEntity<Void> redirectTo(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }
}
