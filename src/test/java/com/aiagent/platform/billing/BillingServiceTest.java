package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.billing.dto.BillingResponse;
import com.aiagent.platform.billing.dto.BillingUsageResponse;
import com.aiagent.platform.billing.dto.CheckoutResponse;
import com.aiagent.platform.billing.stripe.StripeGateway;
import com.aiagent.platform.llm.LlmUsageRecord;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.llm.UsageRequestStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (organization/membership/quota persistence, real RBAC via {@code
 * OrganizationMembershipService}), {@link StripeGateway} mocked so no automated test ever calls
 * the real Stripe API. Covers plan resolution/usage computation, the checkout flow (customer
 * reuse, price-id mapping, rejecting an invalid plan), the portal flow, cancel-at-period-end, and
 * that {@link BillingService#applyPlanLimits} writes into the EXISTING {@code
 * OrganizationLlmQuota} row rather than a second quota mechanism.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "STRIPE_PRICE_STARTER=price_starter_test",
        "STRIPE_PRICE_PRO=price_pro_test",
        "STRIPE_PRICE_BUSINESS=price_business_test",
        "STRIPE_SUCCESS_URL=https://app.example.com/billing?checkout=success",
        "STRIPE_CANCEL_URL=https://app.example.com/billing?checkout=cancel",
})
@Transactional
class BillingServiceTest {

    @Autowired
    private BillingService billingService;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository usageRecordRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private com.aiagent.platform.agent.AgentRepository agentRepository;

    @Autowired
    private com.aiagent.platform.auth.UserRepository userRepository;

    @Autowired
    private com.aiagent.platform.organization.OrganizationMembershipService organizationMembershipService;

    @Autowired
    private com.aiagent.platform.rbac.RoleRepository roleRepository;

    @MockitoBean
    private StripeGateway stripeGateway;

    private UUID organizationId;
    private Long ownerUserId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Billing Test Org " + UUID.randomUUID());
        organization.setSlug("billing-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        com.aiagent.platform.auth.User owner = new com.aiagent.platform.auth.User();
        owner.setUsername("billingowner" + UUID.randomUUID());
        owner.setEmail(owner.getUsername() + "@example.com");
        owner.setPasswordHash("hash");
        ownerUserId = userRepository.saveAndFlush(owner).getNumericId();

        UUID ownerRoleId = roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow().getId();
        organizationMembershipService.addMember(
                organizationId, ownerUserId, ownerRoleId, com.aiagent.platform.organization.MembershipStatus.ACTIVE);
    }

    @Test
    void getBillingLazilyProvisionsAFreeBillingRowAndAppliesFreeLimitsToTheExistingQuota() {
        when(stripeGateway.isConfigured()).thenReturn(false);

        BillingResponse response = billingService.getBilling(organizationId, ownerUserId);

        assertThat(response.plan()).isEqualTo(BillingPlan.FREE);
        assertThat(response.subscriptionStatus()).isEqualTo(SubscriptionStatus.NONE);
        assertThat(billingRepository.findByOrganizationId(organizationId)).isPresent();
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(quota.isEnabled()).isTrue();
        assertThat(quota.getMonthlyRequestLimit()).isGreaterThan(0);
    }

    @Test
    void getBillingIsIdempotentAndNeverCreatesASecondBillingRow() {
        billingService.getBilling(organizationId, ownerUserId);
        billingService.getBilling(organizationId, ownerUserId);

        assertThat(billingRepository.findAll().stream().filter(b -> b.getOrganizationId().equals(organizationId)).count())
                .isEqualTo(1);
    }

    @Test
    void checkoutReusesAnExistingStripeCustomerRatherThanCreatingASecondOne() {
        when(stripeGateway.createCustomer(anyString(), anyString())).thenReturn("cus_123");
        when(stripeGateway.createCheckoutSession(any(), any(), any(), any(), any()))
                .thenReturn(new StripeGateway.CheckoutSessionResult("sess_1", "https://checkout.stripe.com/1"));

        CheckoutResponse first = billingService.createCheckoutSession(organizationId, ownerUserId, BillingPlan.STARTER);
        CheckoutResponse second = billingService.createCheckoutSession(organizationId, ownerUserId, BillingPlan.PRO);

        assertThat(first.checkoutUrl()).isEqualTo("https://checkout.stripe.com/1");
        assertThat(second.checkoutUrl()).isEqualTo("https://checkout.stripe.com/1");
        verify(stripeGateway, org.mockito.Mockito.times(1)).createCustomer(any(), any());
    }

    @Test
    void checkoutMapsTheRequestedPlanToItsConfiguredStripePriceIdNeverAcceptingOneFromTheCaller() {
        when(stripeGateway.createCustomer(anyString(), anyString())).thenReturn("cus_456");
        when(stripeGateway.createCheckoutSession(any(), any(), any(), any(), any()))
                .thenReturn(new StripeGateway.CheckoutSessionResult("sess_2", "https://checkout.stripe.com/2"));

        billingService.createCheckoutSession(organizationId, ownerUserId, BillingPlan.PRO);

        verify(stripeGateway).createCheckoutSession(
                org.mockito.ArgumentMatchers.eq("cus_456"),
                org.mockito.ArgumentMatchers.eq("price_pro_test"),
                org.mockito.ArgumentMatchers.eq(organizationId.toString()),
                anyString(),
                anyString());
    }

    @Test
    void checkoutForFreeIsRejectedSinceItHasNoStripeCheckout() {
        assertThatThrownBy(() -> billingService.createCheckoutSession(organizationId, ownerUserId, BillingPlan.FREE))
                .isInstanceOf(InvalidBillingPlanException.class);
    }

    @Test
    void portalRequiresAnExistingStripeCustomer() {
        assertThatThrownBy(() -> billingService.createPortalSession(organizationId, ownerUserId))
                .isInstanceOf(BillingCustomerNotFoundException.class);
    }

    @Test
    void portalReturnsTheGatewaysUrlOnceACustomerExists() {
        when(stripeGateway.createCustomer(anyString(), anyString())).thenReturn("cus_789");
        when(stripeGateway.createCheckoutSession(any(), any(), any(), any(), any()))
                .thenReturn(new StripeGateway.CheckoutSessionResult("sess_3", "https://checkout.stripe.com/3"));
        billingService.createCheckoutSession(organizationId, ownerUserId, BillingPlan.STARTER);
        when(stripeGateway.createPortalSession(anyString(), anyString())).thenReturn("https://billing.stripe.com/portal/1");

        var portal = billingService.createPortalSession(organizationId, ownerUserId);

        assertThat(portal.portalUrl()).isEqualTo("https://billing.stripe.com/portal/1");
    }

    @Test
    void applyPlanLimitsWritesIntoTheExistingOrganizationLlmQuotaRowRatherThanACreatingSecondQuotaMechanism() {
        billingService.applyPlanLimits(organizationId, BillingPlan.BUSINESS);

        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(quota.isEnabled()).isTrue();
        assertThat(quota.getMonthlyRequestLimit()).isEqualTo(25000);
        assertThat(quota.getMonthlyTokenLimit()).isEqualTo(15000000L + 15000000L);
    }

    @Test
    void applyPlanLimitsUpdatesAnAlreadyExistingQuotaRowInPlaceRatherThanDuplicatingIt() {
        billingService.applyPlanLimits(organizationId, BillingPlan.FREE);
        billingService.applyPlanLimits(organizationId, BillingPlan.STARTER);

        assertThat(quotaRepository.findAll().stream().filter(q -> q.getOrganizationId().equals(organizationId)).count()).isEqualTo(1);
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(quota.getMonthlyRequestLimit()).isEqualTo(1000);
    }

    @Test
    void usageReflectsRealUsageRecordsWithinTheCurrentPeriodAndComputesRemainingCorrectly() {
        billingService.applyPlanLimits(organizationId, BillingPlan.FREE);
        billingService.getBilling(organizationId, ownerUserId);
        com.aiagent.platform.agent.Agent usageAgent = new com.aiagent.platform.agent.Agent();
        usageAgent.setOrganizationId(organizationId);
        usageAgent.setName("Usage Test Agent");
        usageAgent.setSystemPrompt("You are helpful.");
        usageAgent.setModel("claude-sonnet-5");
        usageAgent.setProvider(com.aiagent.platform.llm.LlmProviderType.ANTHROPIC);
        usageAgent.setTemperature(0.7);
        usageAgent.setMaxTokens(500);
        usageAgent.setStatus(com.aiagent.platform.agent.AgentStatus.ACTIVE);
        UUID agentId = agentRepository.saveAndFlush(usageAgent).getId();
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(com.aiagent.platform.llm.LlmProviderType.ANTHROPIC);
        record.setModel("claude-sonnet-5");
        record.setInputTokens(100);
        record.setOutputTokens(50);
        record.setTotalTokens(150);
        record.setStatus(UsageRequestStatus.SUCCESS);
        usageRecordRepository.saveAndFlush(record);

        BillingUsageResponse usage = billingService.getUsage(organizationId, ownerUserId);

        assertThat(usage.usedRequests()).isEqualTo(1);
        assertThat(usage.usedInputTokens()).isEqualTo(100);
        assertThat(usage.usedOutputTokens()).isEqualTo(50);
        assertThat(usage.remainingRequests()).isEqualTo(usage.includedRequestLimit() - 1);
    }

    @Test
    void cancelAtPeriodEndRequiresAnActiveSubscription() {
        assertThatThrownBy(() -> billingService.cancelAtPeriodEnd(organizationId, ownerUserId))
                .isInstanceOf(BillingCustomerNotFoundException.class);
    }

    @Test
    void revertToFreeNeverDeletesAnyOrganizationDataOnlyLowersFutureLimits() {
        billingService.applyPlanLimits(organizationId, BillingPlan.BUSINESS);
        OrganizationBilling billing = billingService.getOrCreateBilling(organizationId);
        billing.setStripeCustomerId("cus_downgrade");
        billing.setPlan(BillingPlan.BUSINESS);
        billing.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
        com.aiagent.platform.agent.Agent agent = new com.aiagent.platform.agent.Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Existing Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(com.aiagent.platform.llm.LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(com.aiagent.platform.agent.AgentStatus.ACTIVE);
        agentRepository.saveAndFlush(agent);

        billingService.revertToFree("cus_downgrade");

        assertThat(billingRepository.findByOrganizationId(organizationId).orElseThrow().getPlan()).isEqualTo(BillingPlan.FREE);
        assertThat(agentRepository.existsById(agent.getId())).isTrue();
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(quota.getMonthlyRequestLimit()).isEqualTo(100);
    }
}
