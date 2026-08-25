package com.aiagent.platform.voice;

import com.aiagent.platform.billing.BillingPlansProperties;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.PlanLimits;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Voice-minute quota enforcement -- deliberately a SEPARATE, small service from {@code
 * PlanLimitService} (billing package) rather than a new dependency of it: {@code
 * PlanLimitService} has no knowledge the {@code voice} package exists, keeping the dependency
 * direction one-way (voice depends on billing, never the reverse), exactly like {@code
 * WhatsAppConnectionService} already depends on {@code PlanLimitService}/{@code
 * BillingCapability} without billing needing to know WhatsApp exists.
 *
 * <p><strong>Design decision (see the phase's own explicit "document the decision" requirement):
 * </strong> voice minutes are tracked and enforced entirely independently of {@code
 * OrganizationLlmQuota}/{@code LlmUsageGuard} -- a phone call's duration is never counted as LLM
 * tokens, and an LLM call placed during a voice session is still, separately, fully governed by
 * the existing, unmodified {@code LlmUsageGuard}. The usage period is a fixed UTC calendar month
 * (the same convention {@code BillingService} already uses for an organization with no active
 * Stripe subscription) rather than Stripe's own billing period, since Stripe does not track
 * voice minutes at all in this phase -- there is nothing to align the period with.
 *
 * <p>Mirrors {@code PlanLimitService}'s "not yet onboarded to billing -- do not enforce" rule:
 * an organization with no {@code OrganizationBilling} row yet is not gated on voice minutes at
 * all (fails open), consistent with every other count-based limit in this codebase.
 */
@Service
public class VoicePlanUsageService {

    private static final int SECONDS_PER_MINUTE = 60;
    /** Sentinel meaning "no monthly cap" -- see {@code PlanLimits#maxVoiceMinutesPerMonth}'s Javadoc. */
    private static final long UNLIMITED = -1L;

    private final OrganizationBillingRepository billingRepository;
    private final BillingPlansProperties plansProperties;
    private final VoiceUsageRecordRepository voiceUsageRecordRepository;

    public VoicePlanUsageService(
            OrganizationBillingRepository billingRepository,
            BillingPlansProperties plansProperties,
            VoiceUsageRecordRepository voiceUsageRecordRepository) {
        this.billingRepository = billingRepository;
        this.plansProperties = plansProperties;
        this.voiceUsageRecordRepository = voiceUsageRecordRepository;
    }

    @Transactional(readOnly = true)
    public boolean hasMinutesRemaining(UUID organizationId) {
        Optional<PlanLimits> limits = resolveLimits(organizationId);
        if (limits.isEmpty() || limits.get().maxVoiceMinutesPerMonth() == UNLIMITED) {
            return true;
        }
        long usedSeconds = voiceUsageRecordRepository.sumDurationSecondsSince(organizationId, currentUtcMonthStart());
        long capSeconds = limits.get().maxVoiceMinutesPerMonth() * SECONDS_PER_MINUTE;
        return usedSeconds < capSeconds;
    }

    private Optional<PlanLimits> resolveLimits(UUID organizationId) {
        return billingRepository.findByOrganizationId(organizationId).map(billing -> plansProperties.require(billing.getPlan()));
    }

    private LocalDateTime currentUtcMonthStart() {
        return LocalDate.now(java.time.ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay();
    }
}
