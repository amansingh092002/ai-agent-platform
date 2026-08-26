package com.aiagent.platform.instagram;

import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public, unauthenticated Meta Instagram webhook endpoints -- contains zero business logic
 * (see {@link InstagramWebhookService}'s Javadoc for the full processing pipeline), mirroring
 * {@code WhatsAppWebhookController}'s identical "thin controller, all logic in the service"
 * convention. Unauthenticated at the application level by necessity (Meta's servers carry no
 * JWT), but never unverified -- see {@code SecurityConfig}'s explicit one-path-at-a-time public
 * allow-list.
 *
 * <p>{@code payload} is bound as a raw {@code String} deliberately -- Meta's signature is
 * computed over the exact raw request bytes, and a parsed-then-reserialized DTO would not
 * reproduce them.
 */
@RestController
public class InstagramWebhookController {

    private final InstagramWebhookService instagramWebhookService;

    public InstagramWebhookController(InstagramWebhookService instagramWebhookService) {
        this.instagramWebhookService = instagramWebhookService;
    }

    @GetMapping("/api/public/instagram/webhook")
    public ResponseEntity<String> verify(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        Optional<String> verifiedChallenge = instagramWebhookService.verifySubscription(mode, token, challenge);
        return verifiedChallenge
                .map(value -> ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(value))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.FORBIDDEN).build());
    }

    @PostMapping("/api/public/instagram/webhook")
    public ResponseEntity<Void> receive(
            @RequestBody String payload, @RequestHeader(name = "X-Hub-Signature-256", required = false) String signatureHeader) {
        instagramWebhookService.handleWebhookEvent(payload, signatureHeader);
        return ResponseEntity.ok().build();
    }
}
