package com.aiagent.platform.whatsapp;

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
 * The public, unauthenticated Meta WhatsApp webhook endpoints -- contains zero business logic
 * (see {@link WhatsAppWebhookService}'s Javadoc for the full processing pipeline), mirroring
 * {@code StripeWebhookController}'s identical "thin controller, all logic in the service"
 * convention. Unauthenticated at the application level by necessity (Meta's servers carry no
 * JWT), but never unverified -- see {@code SecurityConfig}'s explicit one-path-at-a-time public
 * allow-list.
 *
 * <p>{@code payload} is bound as a raw {@code String} deliberately, same reasoning as {@code
 * StripeWebhookController}: Meta's signature is computed over the exact raw request bytes, and a
 * parsed-then-reserialized DTO would not reproduce them.
 */
@RestController
public class WhatsAppWebhookController {

    private final WhatsAppWebhookService whatsAppWebhookService;

    public WhatsAppWebhookController(WhatsAppWebhookService whatsAppWebhookService) {
        this.whatsAppWebhookService = whatsAppWebhookService;
    }

    @GetMapping("/api/public/whatsapp/webhook")
    public ResponseEntity<String> verify(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        Optional<String> verifiedChallenge = whatsAppWebhookService.verifySubscription(mode, token, challenge);
        return verifiedChallenge
                .map(value -> ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(value))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.FORBIDDEN).build());
    }

    @PostMapping("/api/public/whatsapp/webhook")
    public ResponseEntity<Void> receive(
            @RequestBody String payload, @RequestHeader(name = "X-Hub-Signature-256", required = false) String signatureHeader) {
        whatsAppWebhookService.handleWebhookEvent(payload, signatureHeader);
        return ResponseEntity.ok().build();
    }
}
