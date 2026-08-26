package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.BillingPlansProperties;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.PlanLimits;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Covers the phase's explicit "track voice usage separately, document the decision" requirement. */
class VoicePlanUsageServiceTest {

    private PlanLimits limitsWithVoiceMinutes(long maxVoiceMinutesPerMonth) {
        return new PlanLimits(
                1000, 500_000, 500_000, 10, 10, 100, 20, true, true, true, true, true, true, true, maxVoiceMinutesPerMonth, true, true,
                java.util.EnumSet.allOf(com.aiagent.platform.router.ModelTier.class));
    }

    @Test
    void anOrganizationWithNoBillingRowIsNotEnforcedAgainstAtAll() {
        OrganizationBillingRepository billingRepository = mock(OrganizationBillingRepository.class);
        BillingPlansProperties plansProperties = mock(BillingPlansProperties.class);
        VoiceUsageRecordRepository usageRepository = mock(VoiceUsageRecordRepository.class);
        when(billingRepository.findByOrganizationId(any())).thenReturn(Optional.empty());
        VoicePlanUsageService service = new VoicePlanUsageService(billingRepository, plansProperties, usageRepository);

        assertThat(service.hasMinutesRemaining(UUID.randomUUID())).isTrue();
    }

    @Test
    void unlimitedSentinelNeverChecksUsage() {
        OrganizationBillingRepository billingRepository = mock(OrganizationBillingRepository.class);
        BillingPlansProperties plansProperties = mock(BillingPlansProperties.class);
        VoiceUsageRecordRepository usageRepository = mock(VoiceUsageRecordRepository.class);
        UUID organizationId = UUID.randomUUID();
        OrganizationBilling billing = new OrganizationBilling();
        billing.setPlan(BillingPlan.BUSINESS);
        when(billingRepository.findByOrganizationId(organizationId)).thenReturn(Optional.of(billing));
        when(plansProperties.require(BillingPlan.BUSINESS)).thenReturn(limitsWithVoiceMinutes(-1));

        assertThat(new VoicePlanUsageService(billingRepository, plansProperties, usageRepository).hasMinutesRemaining(organizationId)).isTrue();
        org.mockito.Mockito.verifyNoInteractions(usageRepository);
    }

    @Test
    void withinTheMonthlyCapHasMinutesRemaining() {
        OrganizationBillingRepository billingRepository = mock(OrganizationBillingRepository.class);
        BillingPlansProperties plansProperties = mock(BillingPlansProperties.class);
        VoiceUsageRecordRepository usageRepository = mock(VoiceUsageRecordRepository.class);
        UUID organizationId = UUID.randomUUID();
        OrganizationBilling billing = new OrganizationBilling();
        billing.setPlan(BillingPlan.PRO);
        when(billingRepository.findByOrganizationId(organizationId)).thenReturn(Optional.of(billing));
        when(plansProperties.require(BillingPlan.PRO)).thenReturn(limitsWithVoiceMinutes(500));
        when(usageRepository.sumDurationSecondsSince(eq(organizationId), any())).thenReturn(60L * 100);

        assertThat(new VoicePlanUsageService(billingRepository, plansProperties, usageRepository).hasMinutesRemaining(organizationId)).isTrue();
    }

    @Test
    void exceedingTheMonthlyCapHasNoMinutesRemaining() {
        OrganizationBillingRepository billingRepository = mock(OrganizationBillingRepository.class);
        BillingPlansProperties plansProperties = mock(BillingPlansProperties.class);
        VoiceUsageRecordRepository usageRepository = mock(VoiceUsageRecordRepository.class);
        UUID organizationId = UUID.randomUUID();
        OrganizationBilling billing = new OrganizationBilling();
        billing.setPlan(BillingPlan.PRO);
        when(billingRepository.findByOrganizationId(organizationId)).thenReturn(Optional.of(billing));
        when(plansProperties.require(BillingPlan.PRO)).thenReturn(limitsWithVoiceMinutes(500));
        when(usageRepository.sumDurationSecondsSince(eq(organizationId), any())).thenReturn(60L * 500);

        assertThat(new VoicePlanUsageService(billingRepository, plansProperties, usageRepository).hasMinutesRemaining(organizationId)).isFalse();
    }

    @Test
    void aFreePlanWithZeroVoiceMinutesHasNoneRemainingEvenWithNoUsageYet() {
        OrganizationBillingRepository billingRepository = mock(OrganizationBillingRepository.class);
        BillingPlansProperties plansProperties = mock(BillingPlansProperties.class);
        VoiceUsageRecordRepository usageRepository = mock(VoiceUsageRecordRepository.class);
        UUID organizationId = UUID.randomUUID();
        OrganizationBilling billing = new OrganizationBilling();
        billing.setPlan(BillingPlan.FREE);
        when(billingRepository.findByOrganizationId(organizationId)).thenReturn(Optional.of(billing));
        when(plansProperties.require(BillingPlan.FREE)).thenReturn(limitsWithVoiceMinutes(0));
        when(usageRepository.sumDurationSecondsSince(eq(organizationId), any())).thenReturn(0L);

        assertThat(new VoicePlanUsageService(billingRepository, plansProperties, usageRepository).hasMinutesRemaining(organizationId)).isFalse();
    }
}
