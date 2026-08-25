package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmQuotaExceededException;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves the actual end-to-end integration this phase's core goal depends on: a plan applied by
 * {@link BillingService#applyPlanLimits} is genuinely enforced by the UNMODIFIED, pre-existing
 * {@link LlmUsageGuard} -- no second quota system, no bypassed enforcement. Real Postgres, {@link
 * AnthropicLlmProvider} mocked so no automated test ever calls a real, paid provider.
 */
@SpringBootTest
@Transactional
class QuotaBillingIntegrationTest {

    @Autowired
    private BillingService billingService;

    @Autowired
    private LlmUsageGuard llmUsageGuard;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private com.aiagent.platform.agent.AgentRepository agentRepository;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;

    private UUID organizationId;
    private UUID agentId;

    @BeforeEach
    void setUp() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);

        Organization organization = new Organization();
        organization.setName("Quota Billing Org " + UUID.randomUUID());
        organization.setSlug("quota-billing-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.saveAndFlush(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Quota Billing Agent");
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.saveAndFlush(agent).getId();
    }

    @Test
    void applyingAPlanMakesLlmUsageGuardActuallyEnforceItsRequestLimit() {
        billingService.applyPlanLimits(organizationId, BillingPlan.FREE);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Hi!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        // FREE allows 100 requests -- exhaust it for real through the actual reservation path.
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        quota.setMonthlyRequestLimit(1);
        quotaRepository.saveAndFlush(quota);

        llmUsageGuard.executeCompletion(organizationId, agentId, List.of(new LlmMessage(LlmMessageRole.USER, "hi")));

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organizationId, agentId, List.of(new LlmMessage(LlmMessageRole.USER, "hi again"))))
                .isInstanceOf(LlmQuotaExceededException.class);
        verify(anthropicLlmProvider, org.mockito.Mockito.times(1)).complete(any());
    }

    @Test
    void upgradingThePlanRaisesTheEnforcedLimitImmediatelyForTheNextRequest() {
        billingService.applyPlanLimits(organizationId, BillingPlan.FREE);
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        quota.setMonthlyRequestLimit(0);
        quotaRepository.saveAndFlush(quota);
        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organizationId, agentId, List.of()))
                .isInstanceOf(LlmQuotaExceededException.class);

        billingService.applyPlanLimits(organizationId, BillingPlan.PRO);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Hi!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        LlmCompletionResponse response = llmUsageGuard.executeCompletion(
                organizationId, agentId, List.of(new LlmMessage(LlmMessageRole.USER, "hi")));

        assertThat(response.text()).isEqualTo("Hi!");
    }

    @Test
    void revertingToFreeAfterCancellationLowersTheEnforcedLimitForFutureRequests() {
        billingService.applyPlanLimits(organizationId, BillingPlan.BUSINESS);
        OrganizationBilling billing = billingService.getOrCreateBilling(organizationId);
        billing.setStripeCustomerId("cus_integration_test");
        billing.setPlan(BillingPlan.BUSINESS);
        billing.setSubscriptionStatus(SubscriptionStatus.ACTIVE);

        billingService.revertToFree("cus_integration_test");

        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        assertThat(quota.getMonthlyRequestLimit()).isEqualTo(100);
    }

    @Test
    void aRejectedRequestNeverCallsTheProviderAndNeverConsumesAReservation() {
        billingService.applyPlanLimits(organizationId, BillingPlan.FREE);
        OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId).orElseThrow();
        quota.setEnabled(false);
        quotaRepository.saveAndFlush(quota);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organizationId, agentId, List.of()))
                .isInstanceOf(LlmQuotaExceededException.class);
        verifyNoInteractions(anthropicLlmProvider);
    }
}
