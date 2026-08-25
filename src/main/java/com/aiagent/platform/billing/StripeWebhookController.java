package com.aiagent.platform.billing;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The public, unauthenticated Stripe webhook endpoint -- unauthenticated at the application
 * level by necessity (Stripe's servers carry no JWT), but never unverified: {@link
 * StripeWebhookService#handleWebhook} rejects any payload whose {@code Stripe-Signature} header
 * doesn't verify against {@code STRIPE_WEBHOOK_SECRET} before it is ever parsed for content. See
 * {@code SecurityConfig}'s explicit one-path-at-a-time public allow-list, mirroring the OAuth
 * callback endpoints' identical reasoning.
 *
 * <p>{@code payload} is bound as a raw {@code String} deliberately -- Stripe's signature is
 * computed over the exact raw request bytes; a {@code @RequestBody} DTO that gets parsed and
 * re-serialized would not reproduce the same bytes and would make every signature verification
 * fail.
 */
@RestController
public class StripeWebhookController {

    private final StripeWebhookService stripeWebhookService;

    public StripeWebhookController(StripeWebhookService stripeWebhookService) {
        this.stripeWebhookService = stripeWebhookService;
    }

    @PostMapping("/api/public/stripe/webhook")
    public ResponseEntity<Void> webhook(
            @RequestBody String payload, @RequestHeader("Stripe-Signature") String signatureHeader) {
        stripeWebhookService.handleWebhook(payload, signatureHeader);
        return ResponseEntity.ok().build();
    }
}
