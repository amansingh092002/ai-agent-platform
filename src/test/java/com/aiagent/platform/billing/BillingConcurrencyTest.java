package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.billing.stripe.StripeGateway;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.Invoice;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Real, independent threads racing real Postgres transactions -- like {@code
 * GoogleTokenRefreshServiceTest}'s concurrency test, this class does NOT use {@code
 * @Transactional} (a rollback on the main test thread would not undo what other threads
 * committed); every row created here is deleted manually in {@link #tearDown}.
 */
@SpringBootTest
@TestPropertySource(properties = "STRIPE_WEBHOOK_SECRET=whsec_concurrency_test")
class BillingConcurrencyTest {

    @Autowired
    private StripeWebhookService stripeWebhookService;

    @Autowired
    private BillingService billingService;

    @Autowired
    private StripeWebhookEventRepository eventRepository;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    @Autowired
    private com.aiagent.platform.llm.OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private StripeGateway stripeGateway;

    private UUID organizationId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Billing Concurrency Org " + UUID.randomUUID());
        organization.setSlug("billing-concurrency-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.saveAndFlush(organization).getId();
    }

    @AfterEach
    void tearDown() {
        quotaRepository.findByOrganizationId(organizationId).ifPresent(quotaRepository::delete);
        billingRepository.findByOrganizationId(organizationId).ifPresent(billingRepository::delete);
        organizationRepository.deleteById(organizationId);
        eventRepository.findByStripeEventId("evt_concurrency").ifPresent(eventRepository::delete);
    }

    @Test
    void concurrentDeliveryOfTheSameWebhookEventIdIsProcessedExactlyOnce() throws InterruptedException {
        Event event = mock(Event.class);
        when(event.getId()).thenReturn("evt_concurrency");
        when(event.getType()).thenReturn("invoice.payment_failed");
        Invoice invoice = mock(Invoice.class);
        when(invoice.getCustomer()).thenReturn("cus_concurrency_unknown");
        EventDataObjectDeserializer deserializer = mock(EventDataObjectDeserializer.class);
        when(deserializer.getObject()).thenReturn(Optional.of(invoice));
        when(event.getDataObjectDeserializer()).thenReturn(deserializer);
        when(stripeGateway.constructEvent(anyString(), anyString(), anyString())).thenReturn(event);

        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);
        List<AtomicReference<Object>> results = new java.util.ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            results.add(new AtomicReference<>());
        }

        try {
            for (int i = 0; i < threadCount; i++) {
                int index = i;
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        go.await(5, TimeUnit.SECONDS);
                        stripeWebhookService.handleWebhook("payload", "sig");
                        results.get(index).set("ok");
                    } catch (Exception ex) {
                        results.get(index).set(ex);
                    }
                });
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        // Every racing delivery either succeeded outright or was safely skipped as a duplicate --
        // never an unhandled exception escaping to the caller.
        for (AtomicReference<Object> result : results) {
            assertThat(result.get()).isEqualTo("ok");
        }
        assertThat(eventRepository.findAll().stream().filter(e -> e.getStripeEventId().equals("evt_concurrency")).count()).isEqualTo(1);
        assertThat(eventRepository.findByStripeEventId("evt_concurrency").orElseThrow().getStatus()).isEqualTo(WebhookEventStatus.PROCESSED);
    }

    @Test
    void concurrentPlanApplicationsForTheSameOrganizationConvergeOnAConsistentQuotaRowWithoutCorruptingIt() throws InterruptedException {
        int threadCount = 6;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);
        BillingPlan[] plans = {BillingPlan.FREE, BillingPlan.STARTER, BillingPlan.PRO, BillingPlan.BUSINESS, BillingPlan.STARTER, BillingPlan.PRO};
        List<AtomicReference<Object>> results = new java.util.ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            results.add(new AtomicReference<>());
        }

        try {
            for (int i = 0; i < threadCount; i++) {
                int index = i;
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        go.await(5, TimeUnit.SECONDS);
                        billingService.applyPlanLimits(organizationId, plans[index]);
                        results.get(index).set("ok");
                    } catch (Exception ex) {
                        results.get(index).set(ex);
                    }
                });
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        for (AtomicReference<Object> result : results) {
            assertThat(result.get()).isEqualTo("ok");
        }
        // Exactly one quota row exists for the organization regardless of how many concurrent
        // find-or-create attempts raced to create it -- the pessimistic lock (same one
        // LlmUsageGuard's own reservation step uses) serializes them rather than double-inserting.
        assertThat(quotaRepository.findAll().stream().filter(q -> q.getOrganizationId().equals(organizationId)).count()).isEqualTo(1);
    }
}
