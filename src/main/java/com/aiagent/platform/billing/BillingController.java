package com.aiagent.platform.billing;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.billing.dto.BillingResponse;
import com.aiagent.platform.billing.dto.BillingUsageResponse;
import com.aiagent.platform.billing.dto.CheckoutRequest;
import com.aiagent.platform.billing.dto.CheckoutResponse;
import com.aiagent.platform.billing.dto.PortalResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organization-scoped billing management. Reads (status/usage) are available to any active
 * member, matching {@code QuotaController}/{@code CalendarConnectionController}'s established
 * read/write split; every mutation (checkout/portal/cancel) requires the existing {@code
 * ORGANIZATION_MANAGE} permission -- no new permission code is introduced.
 *
 * <p><strong>Nothing here accepts an authoritative billing value from the request.</strong> A
 * checkout request may only name which {@link BillingPlan} it wants ({@link CheckoutRequest}) --
 * never a Stripe Price ID, amount, currency, or subscription status; {@link BillingService} maps
 * the requested plan to a server-configured Stripe Price ID and rejects anything else. There is
 * no endpoint that sets a plan or subscription status directly: that state is written exclusively
 * by {@link StripeWebhookService} from a verified Stripe webhook event.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/billing")
public class BillingController {

    private final BillingService billingService;

    public BillingController(BillingService billingService) {
        this.billingService = billingService;
    }

    @GetMapping("/plans")
    public ResponseEntity<java.util.List<com.aiagent.platform.billing.dto.PlanCatalogEntryResponse>> getPlanCatalog(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(billingService.getPlanCatalog(organizationId, principal.getNumericId()));
    }

    @GetMapping
    public ResponseEntity<BillingResponse> getBilling(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(billingService.getBilling(organizationId, principal.getNumericId()));
    }

    @GetMapping("/usage")
    public ResponseEntity<BillingUsageResponse> getUsage(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(billingService.getUsage(organizationId, principal.getNumericId()));
    }

    @PostMapping("/checkout")
    public ResponseEntity<CheckoutResponse> checkout(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @Valid @RequestBody CheckoutRequest request) {
        return ResponseEntity.ok(billingService.createCheckoutSession(organizationId, principal.getNumericId(), request.plan()));
    }

    @PostMapping("/portal")
    public ResponseEntity<PortalResponse> portal(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(billingService.createPortalSession(organizationId, principal.getNumericId()));
    }

    @PostMapping("/cancel")
    public ResponseEntity<BillingResponse> cancel(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID organizationId) {
        return ResponseEntity.ok(billingService.cancelAtPeriodEnd(organizationId, principal.getNumericId()));
    }
}
