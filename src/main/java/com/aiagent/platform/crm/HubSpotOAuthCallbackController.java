package com.aiagent.platform.crm;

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
 * The public, unauthenticated HubSpot OAuth redirect target -- mirrors {@code
 * GoogleOAuthCallbackController} exactly (see its Javadoc for the full reasoning): a deliberately
 * separate, narrowly-scoped public endpoint (see {@code SecurityConfig}'s explicit one-path-at-a-
 * time public allow-list), never trusting {@code state} as anything other than an opaque lookup
 * key into the server-persisted {@code OAuthState} row.
 */
@RestController
public class HubSpotOAuthCallbackController {

    private static final Logger log = LoggerFactory.getLogger(HubSpotOAuthCallbackController.class);

    private final HubSpotOAuthService hubSpotOAuthService;
    private final String frontendUrl;

    public HubSpotOAuthCallbackController(HubSpotOAuthService hubSpotOAuthService, @Value("${app.frontend-url}") String frontendUrl) {
        this.hubSpotOAuthService = hubSpotOAuthService;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/api/public/integrations/hubspot/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error) {
        if (error != null && !error.isBlank()) {
            log.info("HubSpot OAuth callback returned an error error={}", error);
            return redirectTo(genericErrorUrl());
        }
        try {
            UUID organizationId = hubSpotOAuthService.handleCallback(state, code);
            return redirectTo(frontendUrl + "/organizations/" + organizationId + "/settings?crm=connected");
        } catch (RuntimeException ex) {
            log.warn("HubSpot OAuth callback failed", ex);
            return redirectTo(genericErrorUrl());
        }
    }

    private String genericErrorUrl() {
        return frontendUrl + "/organizations?crm=error";
    }

    private ResponseEntity<Void> redirectTo(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }
}
