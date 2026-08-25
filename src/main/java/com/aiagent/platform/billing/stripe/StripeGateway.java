package com.aiagent.platform.billing.stripe;

import com.aiagent.platform.billing.BillingNotConfiguredException;
import com.aiagent.platform.billing.StripeIntegrationException;
import com.stripe.Stripe;
import com.stripe.exception.ApiConnectionException;
import com.stripe.exception.AuthenticationException;
import com.stripe.exception.InvalidRequestException;
import com.stripe.exception.RateLimitException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Customer;
import com.stripe.model.Event;
import com.stripe.model.Subscription;
import com.stripe.model.checkout.Session;
import com.stripe.net.Webhook;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.SubscriptionUpdateParams;
import com.stripe.param.billingportal.SessionCreateParams;
import com.stripe.param.checkout.SessionCreateParams.LineItem;
import com.stripe.param.checkout.SessionCreateParams.Mode;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * All real calls into the official Stripe Java SDK live here and nowhere else -- mirrors the
 * isolation established by {@code GoogleCalendarApiClient}/{@code HubSpotApiClient} (one class
 * owns the raw third-party integration; every other class speaks only this application's own
 * types). Unlike those, the Stripe SDK itself provides the HTTP layer (static calls configured
 * via {@link Stripe#apiKey}), so no second HTTP abstraction is introduced here.
 *
 * <p>{@code STRIPE_SECRET_KEY} is not required to start the application on any profile -- every
 * method fails fast with {@link BillingNotConfiguredException} the first time it is actually
 * invoked with it unset, matching {@code GoogleCalendarApiClient#isConfigured}'s convention
 * exactly. Automated tests never call the real Stripe API: every caller of this class mocks it
 * directly via {@code @MockitoBean} (a plain Mockito mock of this concrete class), the same
 * pattern already established for the equally SDK-shaped {@code EmbeddingProvider}.
 */
@Component
public class StripeGateway {

    private static final Logger log = LoggerFactory.getLogger(StripeGateway.class);

    private final String secretKey;

    public StripeGateway(@Value("${STRIPE_SECRET_KEY:}") String secretKey) {
        this.secretKey = secretKey;
    }

    @PostConstruct
    void configureSdk() {
        if (isConfigured()) {
            Stripe.apiKey = secretKey;
        }
    }

    public boolean isConfigured() {
        return secretKey != null && !secretKey.isBlank();
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new BillingNotConfiguredException();
        }
    }

    /** Creates a new Stripe Customer. Callers are responsible for reusing an existing one where appropriate -- see {@code BillingService}'s "one organization, one Stripe customer" invariant; this method itself always creates a fresh one. */
    public String createCustomer(String email, String organizationId) {
        requireConfigured();
        try {
            CustomerCreateParams params = CustomerCreateParams.builder()
                    .setEmail(email)
                    .putMetadata("organizationId", organizationId)
                    .build();
            return Customer.create(params).getId();
        } catch (StripeException ex) {
            throw translate("create customer", ex);
        }
    }

    /** {@code organizationId} is stamped as both {@code client_reference_id} and session/subscription metadata -- defense in depth, never actually relied on for tenant resolution (see {@code StripeWebhookService}'s Javadoc: resolution is always by {@code stripeCustomerId}, already known server-side before checkout starts). */
    public CheckoutSessionResult createCheckoutSession(
            String customerId, String priceId, String organizationId, String successUrl, String cancelUrl) {
        requireConfigured();
        try {
            com.stripe.param.checkout.SessionCreateParams params = com.stripe.param.checkout.SessionCreateParams.builder()
                    .setMode(Mode.SUBSCRIPTION)
                    .setCustomer(customerId)
                    .setClientReferenceId(organizationId)
                    .setSuccessUrl(successUrl)
                    .setCancelUrl(cancelUrl)
                    .addLineItem(LineItem.builder().setPrice(priceId).setQuantity(1L).build())
                    .setSubscriptionData(com.stripe.param.checkout.SessionCreateParams.SubscriptionData.builder()
                            .putMetadata("organizationId", organizationId)
                            .build())
                    .putMetadata("organizationId", organizationId)
                    .build();
            Session session = Session.create(params);
            return new CheckoutSessionResult(session.getId(), session.getUrl());
        } catch (StripeException ex) {
            throw translate("create checkout session", ex);
        }
    }

    public String createPortalSession(String customerId, String returnUrl) {
        requireConfigured();
        try {
            SessionCreateParams params = SessionCreateParams.builder()
                    .setCustomer(customerId)
                    .setReturnUrl(returnUrl)
                    .build();
            return com.stripe.model.billingportal.Session.create(params).getUrl();
        } catch (StripeException ex) {
            throw translate("create billing portal session", ex);
        }
    }

    public void setCancelAtPeriodEnd(String subscriptionId, boolean cancelAtPeriodEnd) {
        requireConfigured();
        try {
            Subscription subscription = Subscription.retrieve(subscriptionId);
            SubscriptionUpdateParams params =
                    SubscriptionUpdateParams.builder().setCancelAtPeriodEnd(cancelAtPeriodEnd).build();
            subscription.update(params);
        } catch (StripeException ex) {
            throw translate("update subscription", ex);
        }
    }

    /** Verifies the signature and parses the payload -- see {@code StripeWebhookService}. Never processes an unsigned/forged payload; a signature mismatch surfaces as {@link com.aiagent.platform.billing.InvalidStripeWebhookSignatureException}. */
    public Event constructEvent(String payload, String signatureHeader, String webhookSecret) {
        try {
            return Webhook.constructEvent(payload, signatureHeader, webhookSecret);
        } catch (SignatureVerificationException ex) {
            throw new com.aiagent.platform.billing.InvalidStripeWebhookSignatureException();
        }
    }

    private StripeIntegrationException translate(String operation, StripeException ex) {
        StripeIntegrationException.Category category;
        if (ex instanceof AuthenticationException) {
            category = StripeIntegrationException.Category.AUTHENTICATION_FAILED;
        } else if (ex instanceof InvalidRequestException) {
            category = StripeIntegrationException.Category.INVALID_REQUEST;
        } else if (ex instanceof RateLimitException) {
            category = StripeIntegrationException.Category.RATE_LIMITED;
        } else if (ex instanceof ApiConnectionException) {
            category = StripeIntegrationException.Category.PROVIDER_UNAVAILABLE;
        } else {
            category = StripeIntegrationException.Category.UNKNOWN;
        }
        log.warn("Stripe {} failed category={}", operation, category, ex);
        return new StripeIntegrationException(category, "The billing provider request failed", ex);
    }

    public record CheckoutSessionResult(String sessionId, String checkoutUrl) {
    }
}
