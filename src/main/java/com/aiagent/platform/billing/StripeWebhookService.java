package com.aiagent.platform.billing;

import com.aiagent.platform.billing.stripe.StripeGateway;
import com.stripe.model.Event;
import com.stripe.model.Invoice;
import com.stripe.model.StripeObject;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies and processes inbound Stripe webhook deliveries -- the only way {@link
 * OrganizationBilling} state is ever written from outside this application (see {@code
 * BillingService}'s Javadoc: never trusted directly from a client request). {@code
 * STRIPE_WEBHOOK_SECRET} is required for this to do anything; with it unset, every delivery fails
 * safely with {@link BillingNotConfiguredException} rather than skipping signature verification.
 *
 * <p><strong>Idempotency (do not weaken):</strong> {@link StripeWebhookEvent#getStripeEventId()}
 * is the real guard, backed by a database unique constraint (V21) -- a duplicate delivery of an
 * event already marked {@link WebhookEventStatus#PROCESSED} is recognized and skipped before any
 * side effect runs. A delivery of an event still {@link WebhookEventStatus#RECEIVED} or {@link
 * WebhookEventStatus#FAILED} (Stripe's own automatic retry of a delivery this application
 * couldn't previously confirm) is genuinely reprocessed -- safe because every handler below is
 * itself idempotent (find-or-create/overwrite-with-latest, never "add one more"). A race between
 * two near-simultaneous first deliveries of the same event id is closed by the unique constraint
 * itself: the loser's insert fails with {@link DataIntegrityViolationException}, caught and
 * treated as "someone else is already handling this," not an error.
 *
 * <p><strong>Tenant resolution (do not weaken):</strong> every handler resolves the organization
 * exclusively via {@link BillingService}'s lookup by {@code stripeCustomerId} -- a value this
 * application itself recorded server-side when the customer was created, never anything read
 * from the event payload's own metadata as an authority (see {@code BillingService
 * #applySubscriptionState}'s Javadoc). An event for an unrecognized Stripe customer is logged and
 * safely ignored.
 */
@Service
public class StripeWebhookService {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookService.class);

    private final StripeWebhookEventRepository eventRepository;
    private final StripeGateway stripeGateway;
    private final BillingService billingService;
    private final String webhookSecret;

    public StripeWebhookService(
            StripeWebhookEventRepository eventRepository,
            StripeGateway stripeGateway,
            BillingService billingService,
            @Value("${STRIPE_WEBHOOK_SECRET:}") String webhookSecret) {
        this.eventRepository = eventRepository;
        this.stripeGateway = stripeGateway;
        this.billingService = billingService;
        this.webhookSecret = webhookSecret;
    }

    public void handleWebhook(String payload, String signatureHeader) {
        if (webhookSecret == null || webhookSecret.isBlank()) {
            throw new BillingNotConfiguredException();
        }
        Event event = stripeGateway.constructEvent(payload, signatureHeader, webhookSecret);

        StripeWebhookEvent record = claimOrReuse(event);
        if (record == null) {
            // Already PROCESSED by an earlier delivery -- a true duplicate, safely skipped.
            return;
        }

        try {
            process(event);
            record.setStatus(WebhookEventStatus.PROCESSED);
            record.setProcessedAt(java.time.LocalDateTime.now());
            record.setFailureReason(null);
            eventRepository.save(record);
        } catch (RuntimeException ex) {
            record.setStatus(WebhookEventStatus.FAILED);
            record.setFailureReason("Processing failed -- see server logs for requestId");
            eventRepository.save(record);
            log.error("Stripe webhook processing failed eventId={} eventType={}", event.getId(), event.getType(), ex);
            throw ex;
        }
    }

    /** Returns the ledger row to (re)process, or {@code null} if this event was already {@link WebhookEventStatus#PROCESSED} by an earlier delivery. */
    @Transactional
    StripeWebhookEvent claimOrReuse(Event event) {
        Optional<StripeWebhookEvent> existing = eventRepository.findByStripeEventId(event.getId());
        if (existing.isPresent()) {
            return existing.get().getStatus() == WebhookEventStatus.PROCESSED ? null : existing.get();
        }
        StripeWebhookEvent created = new StripeWebhookEvent();
        created.setStripeEventId(event.getId());
        created.setEventType(event.getType());
        created.setStatus(WebhookEventStatus.RECEIVED);
        try {
            return eventRepository.save(created);
        } catch (DataIntegrityViolationException ex) {
            // Lost a race to a concurrent delivery of the exact same event id -- the winner is
            // already handling (or has already handled) it; nothing further to do here.
            log.info("Stripe webhook event insert raced a concurrent delivery, treating as already handled eventId={}", event.getId());
            return null;
        }
    }

    private void process(Event event) {
        switch (event.getType()) {
            case "customer.subscription.created", "customer.subscription.updated" -> handleSubscriptionUpsert(event);
            case "customer.subscription.deleted" -> handleSubscriptionDeleted(event);
            case "invoice.payment_failed" -> handleInvoicePaymentFailed(event);
            case "checkout.session.completed", "invoice.paid" -> {
                // No state change needed: the organization<->Stripe-customer link was already
                // established server-side at checkout-creation time (see BillingService
                // #createCheckoutSession), and the authoritative subscription state arrives via
                // customer.subscription.created/updated, which Stripe always sends alongside
                // these for a subscription-mode checkout -- see the class Javadoc.
                log.info("Stripe webhook acknowledged eventType={}", event.getType());
            }
            default -> log.info("Stripe webhook received for an unhandled event type -- acknowledged, no action taken eventType={}", event.getType());
        }
    }

    private void handleSubscriptionUpsert(Event event) {
        Subscription subscription = deserialize(event, Subscription.class);
        if (subscription == null) {
            return;
        }
        SubscriptionItem item = subscription.getItems() != null && !subscription.getItems().getData().isEmpty()
                ? subscription.getItems().getData().get(0)
                : null;
        String priceId = item != null && item.getPrice() != null ? item.getPrice().getId() : null;
        BillingPlan plan = billingService.resolvePlanForPriceId(priceId)
                .orElseGet(() -> {
                    log.warn("Stripe subscription price did not match any configured plan price -- keeping current plan customerId={} priceId={}",
                            subscription.getCustomer(), priceId);
                    return billingService.currentPlan(subscription.getCustomer());
                });

        billingService.applySubscriptionState(
                subscription.getCustomer(),
                subscription.getId(),
                priceId,
                plan,
                mapStatus(subscription.getStatus()),
                item != null && item.getCurrentPeriodStart() != null ? Instant.ofEpochSecond(item.getCurrentPeriodStart()) : null,
                item != null && item.getCurrentPeriodEnd() != null ? Instant.ofEpochSecond(item.getCurrentPeriodEnd()) : null,
                Boolean.TRUE.equals(subscription.getCancelAtPeriodEnd()),
                subscription.getTrialEnd() != null ? Instant.ofEpochSecond(subscription.getTrialEnd()) : null);
    }

    private void handleSubscriptionDeleted(Event event) {
        Subscription subscription = deserialize(event, Subscription.class);
        if (subscription == null) {
            return;
        }
        billingService.revertToFree(subscription.getCustomer());
    }

    private void handleInvoicePaymentFailed(Event event) {
        Invoice invoice = deserialize(event, Invoice.class);
        if (invoice == null || invoice.getCustomer() == null) {
            return;
        }
        billingService.markPastDue(invoice.getCustomer());
    }

    /**
     * Stripe's SDK can fail to deserialize an event's data object when the account's configured
     * webhook API version differs from the version this SDK was compiled against ({@code
     * getObject()} then returns empty) -- {@code deserializeUnsafe()} is the documented fallback,
     * used here defensively; a {@code null} return means this specific event's payload could not
     * be understood at all, logged and safely skipped rather than throwing (matching this
     * codebase's "a single degraded input never fails the whole request" convention).
     */
    private <T extends StripeObject> T deserialize(Event event, Class<T> type) {
        try {
            Optional<StripeObject> deserialized = event.getDataObjectDeserializer().getObject();
            StripeObject object = deserialized.isPresent()
                    ? deserialized.get()
                    : event.getDataObjectDeserializer().deserializeUnsafe();
            if (type.isInstance(object)) {
                return type.cast(object);
            }
            log.warn("Stripe webhook event data object was not of the expected type eventId={} eventType={}", event.getId(), event.getType());
            return null;
        } catch (RuntimeException | com.stripe.exception.EventDataObjectDeserializationException ex) {
            log.warn("Stripe webhook event data object could not be deserialized eventId={} eventType={}", event.getId(), event.getType(), ex);
            return null;
        }
    }

    private SubscriptionStatus mapStatus(String stripeStatus) {
        if (stripeStatus == null) {
            return SubscriptionStatus.INCOMPLETE;
        }
        return switch (stripeStatus) {
            case "trialing" -> SubscriptionStatus.TRIALING;
            case "active" -> SubscriptionStatus.ACTIVE;
            case "past_due" -> SubscriptionStatus.PAST_DUE;
            case "canceled", "incomplete_expired" -> SubscriptionStatus.CANCELED;
            case "incomplete" -> SubscriptionStatus.INCOMPLETE;
            case "unpaid" -> SubscriptionStatus.UNPAID;
            default -> {
                log.warn("Unrecognized Stripe subscription status, defaulting to UNPAID stripeStatus={}", stripeStatus);
                yield SubscriptionStatus.UNPAID;
            }
        };
    }
}
