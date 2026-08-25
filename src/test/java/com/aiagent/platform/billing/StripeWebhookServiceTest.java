package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.billing.stripe.StripeGateway;
import com.stripe.model.Event;
import com.stripe.model.Invoice;
import com.stripe.model.Price;
import com.stripe.model.Subscription;
import com.stripe.model.SubscriptionItem;
import com.stripe.model.SubscriptionItemCollection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (the {@link StripeWebhookEvent} idempotency ledger, and {@link
 * OrganizationBilling} state changes via {@link BillingService}), {@link StripeGateway} mocked
 * (signature verification is entirely inside the real Stripe SDK and is never re-implemented
 * here -- this test only proves {@link StripeWebhookService}'s own dispatch/idempotency logic,
 * which is what it actually owns). No automated test ever calls the real Stripe API.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "STRIPE_WEBHOOK_SECRET=whsec_test",
        "STRIPE_PRICE_STARTER=price_starter_test",
        "STRIPE_PRICE_PRO=price_pro_test",
        "STRIPE_PRICE_BUSINESS=price_business_test",
})
@Transactional
class StripeWebhookServiceTest {

    @Autowired
    private StripeWebhookService stripeWebhookService;

    @Autowired
    private StripeWebhookEventRepository eventRepository;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    @Autowired
    private com.aiagent.platform.llm.OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private com.aiagent.platform.organization.OrganizationRepository organizationRepository;

    @MockitoBean
    private StripeGateway stripeGateway;

    private OrganizationBilling billingWithCustomer;

    @BeforeEach
    void setUp() {
        com.aiagent.platform.organization.Organization organization = new com.aiagent.platform.organization.Organization();
        organization.setName("Webhook Org " + java.util.UUID.randomUUID());
        organization.setSlug("webhook-org-" + java.util.UUID.randomUUID());
        organization.setStatus(com.aiagent.platform.organization.OrganizationStatus.ACTIVE);
        java.util.UUID organizationId = organizationRepository.save(organization).getId();

        billingWithCustomer = new OrganizationBilling();
        billingWithCustomer.setOrganizationId(organizationId);
        billingWithCustomer.setPlan(BillingPlan.FREE);
        billingWithCustomer.setSubscriptionStatus(SubscriptionStatus.NONE);
        billingWithCustomer.setStripeCustomerId("cus_webhook_test");
        billingWithCustomer = billingRepository.saveAndFlush(billingWithCustomer);
    }

    private Event mockEvent(String id, String type) {
        Event event = mock(Event.class);
        when(event.getId()).thenReturn(id);
        when(event.getType()).thenReturn(type);
        return event;
    }

    private Subscription subscriptionFixture(String customerId, String status, String priceId) {
        Subscription subscription = mock(Subscription.class);
        when(subscription.getCustomer()).thenReturn(customerId);
        when(subscription.getId()).thenReturn("sub_123");
        when(subscription.getStatus()).thenReturn(status);
        when(subscription.getCancelAtPeriodEnd()).thenReturn(false);
        when(subscription.getTrialEnd()).thenReturn(null);

        SubscriptionItem item = mock(SubscriptionItem.class);
        Price price = mock(Price.class);
        when(price.getId()).thenReturn(priceId);
        when(item.getPrice()).thenReturn(price);
        when(item.getCurrentPeriodStart()).thenReturn(1700000000L);
        when(item.getCurrentPeriodEnd()).thenReturn(1702592000L);

        SubscriptionItemCollection items = mock(SubscriptionItemCollection.class);
        when(items.getData()).thenReturn(List.of(item));
        when(subscription.getItems()).thenReturn(items);
        return subscription;
    }

    private void stubDeserialization(Event event, com.stripe.model.StripeObject object) {
        com.stripe.model.EventDataObjectDeserializer deserializer = mock(com.stripe.model.EventDataObjectDeserializer.class);
        when(deserializer.getObject()).thenReturn(Optional.of(object));
        when(event.getDataObjectDeserializer()).thenReturn(deserializer);
    }

    @Test
    void aValidSubscriptionCreatedEventUpgradesTheOrganizationsPlanAndAppliesItsLimitsToTheQuota() {
        Event event = mockEvent("evt_1", "customer.subscription.created");
        Subscription subscription = subscriptionFixture("cus_webhook_test", "active", "price_starter_test");
        stubDeserialization(event, subscription);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        OrganizationBilling reloaded = billingRepository.findById(billingWithCustomer.getId()).orElseThrow();
        assertThat(reloaded.getPlan()).isEqualTo(BillingPlan.STARTER);
        assertThat(reloaded.getSubscriptionStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(reloaded.getStripeSubscriptionId()).isEqualTo("sub_123");
        var quota = quotaRepository.findByOrganizationId(reloaded.getOrganizationId()).orElseThrow();
        assertThat(quota.getMonthlyRequestLimit()).isEqualTo(1000);
    }

    @Test
    void aDuplicateDeliveryOfAnAlreadyProcessedEventIsSkippedWithoutReapplyingItsEffect() {
        Event event = mockEvent("evt_dup", "customer.subscription.created");
        Subscription subscription = subscriptionFixture("cus_webhook_test", "active", "price_pro_test");
        stubDeserialization(event, subscription);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");
        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(eventRepository.findAll().stream().filter(e -> e.getStripeEventId().equals("evt_dup")).count()).isEqualTo(1);
        assertThat(eventRepository.findByStripeEventId("evt_dup").orElseThrow().getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
    }

    @Test
    void anEventForAnUnrecognizedStripeCustomerIsSafelyIgnored() {
        Event event = mockEvent("evt_unknown_customer", "customer.subscription.created");
        Subscription subscription = subscriptionFixture("cus_never_seen", "active", "price_starter_test");
        stubDeserialization(event, subscription);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(eventRepository.findByStripeEventId("evt_unknown_customer").orElseThrow().getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
        assertThat(billingRepository.findByStripeCustomerId("cus_never_seen")).isEmpty();
    }

    @Test
    void anUnrecognizedPriceIdKeepsTheCurrentPlanRatherThanGuessing() {
        billingWithCustomer.setPlan(BillingPlan.PRO);
        billingRepository.saveAndFlush(billingWithCustomer);
        Event event = mockEvent("evt_unknown_price", "customer.subscription.updated");
        Subscription subscription = subscriptionFixture("cus_webhook_test", "active", "price_unknown_xyz");
        stubDeserialization(event, subscription);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(billingRepository.findById(billingWithCustomer.getId()).orElseThrow().getPlan()).isEqualTo(BillingPlan.PRO);
    }

    @Test
    void aSubscriptionDeletedEventRevertsTheOrganizationToFreeWithoutDeletingAnyData() {
        billingWithCustomer.setPlan(BillingPlan.BUSINESS);
        billingWithCustomer.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billingWithCustomer);
        Event event = mockEvent("evt_deleted", "customer.subscription.deleted");
        Subscription subscription = subscriptionFixture("cus_webhook_test", "canceled", "price_business_test");
        stubDeserialization(event, subscription);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        OrganizationBilling reloaded = billingRepository.findById(billingWithCustomer.getId()).orElseThrow();
        assertThat(reloaded.getPlan()).isEqualTo(BillingPlan.FREE);
        assertThat(reloaded.getSubscriptionStatus()).isEqualTo(SubscriptionStatus.CANCELED);
    }

    @Test
    void anInvoicePaymentFailedEventMarksAnActiveSubscriptionPastDue() {
        billingWithCustomer.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billingWithCustomer);
        Event event = mockEvent("evt_invoice_failed", "invoice.payment_failed");
        Invoice invoice = mock(Invoice.class);
        when(invoice.getCustomer()).thenReturn("cus_webhook_test");
        stubDeserialization(event, invoice);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(billingRepository.findById(billingWithCustomer.getId()).orElseThrow().getSubscriptionStatus())
                .isEqualTo(SubscriptionStatus.PAST_DUE);
    }

    @Test
    void anUnhandledEventTypeIsAcknowledgedRatherThanFailing() {
        Event event = mockEvent("evt_unhandled", "payment_intent.succeeded");
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(eventRepository.findByStripeEventId("evt_unhandled").orElseThrow().getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
    }

    @Test
    void aCheckoutSessionCompletedEventIsAcknowledgedWithoutNeedingToDeserializeTheSession() {
        Event event = mockEvent("evt_checkout", "checkout.session.completed");
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        stripeWebhookService.handleWebhook("payload", "sig");

        assertThat(eventRepository.findByStripeEventId("evt_checkout").orElseThrow().getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
    }

    @Test
    void anInvalidSignatureIsRejectedBeforeAnyEventIsPersisted() {
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenThrow(new InvalidStripeWebhookSignatureException());

        assertThatThrownBy(() -> stripeWebhookService.handleWebhook("payload", "bad-sig"))
                .isInstanceOf(InvalidStripeWebhookSignatureException.class);
        assertThat(eventRepository.findAll()).isEmpty();
    }

    @Test
    void webhookProcessingFailsSafelyWhenStripeWebhookSecretIsNotConfigured() {
        // This test class sets STRIPE_WEBHOOK_SECRET via @TestPropertySource, so build a
        // service instance directly with a blank secret to exercise the "not configured" path
        // without needing a second Spring context.
        StripeWebhookService unconfigured = new StripeWebhookService(eventRepository, stripeGateway, mock(BillingService.class), "");

        assertThatThrownBy(() -> unconfigured.handleWebhook("payload", "sig")).isInstanceOf(BillingNotConfiguredException.class);
    }
}
