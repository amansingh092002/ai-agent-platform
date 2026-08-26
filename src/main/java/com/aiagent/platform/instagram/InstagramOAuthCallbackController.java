package com.aiagent.platform.instagram;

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
 * The public, unauthenticated Instagram OAuth redirect target -- Meta sends the customer's
 * browser here directly with no JWT available, so this is a deliberately separate, narrowly-
 * scoped public endpoint (see {@code SecurityConfig}'s explicit one-path-at-a-time public
 * allow-list), distinct from every other Instagram endpoint (all under {@code
 * /api/organizations/{organizationId}/instagram/**}, all authenticated). Mirrors {@code
 * GoogleOAuthCallbackController} exactly.
 *
 * <p>Never trusts {@code state} as anything other than an opaque lookup key into the
 * server-persisted {@code OAuthState} row -- see {@link InstagramOAuthService#handleCallback} for
 * the actual validation. Always ends in an HTTP redirect back to the dashboard frontend, success
 * or failure, so the customer's browser never sees a bare JSON error for what is fundamentally a
 * browser-navigation flow.
 */
@RestController
public class InstagramOAuthCallbackController {

    private static final Logger log = LoggerFactory.getLogger(InstagramOAuthCallbackController.class);

    private final InstagramOAuthService instagramOAuthService;
    private final String frontendUrl;

    public InstagramOAuthCallbackController(
            InstagramOAuthService instagramOAuthService, @Value("${app.frontend-url}") String frontendUrl) {
        this.instagramOAuthService = instagramOAuthService;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/api/public/integrations/instagram/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error) {
        if (error != null && !error.isBlank()) {
            log.info("Instagram OAuth callback returned an error error={}", error);
            return redirectTo(genericErrorUrl());
        }
        try {
            UUID organizationId = instagramOAuthService.handleCallback(state, code);
            return redirectTo(frontendUrl + "/organizations/" + organizationId + "/settings?instagram=connected");
        } catch (RuntimeException ex) {
            log.warn("Instagram OAuth callback failed", ex);
            return redirectTo(genericErrorUrl());
        }
    }

    private String genericErrorUrl() {
        return frontendUrl + "/organizations?instagram=error";
    }

    private ResponseEntity<Void> redirectTo(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }
}
