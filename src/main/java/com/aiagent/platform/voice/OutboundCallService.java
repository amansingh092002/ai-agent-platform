package com.aiagent.platform.voice;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The single entry point for every outbound call this application ever places -- both the
 * immediate "Call Now" dashboard action and the database-backed {@link OutboundCallSchedule}
 * queue ({@link OutboundCallScheduler}) route through the exact same {@link
 * #attemptCall}/policy-check path, so there is no second, less-guarded way to place a call. Every
 * attempt is checked against {@link OutboundCallPolicyService} (do-not-call, quiet hours, rate
 * limits, duplicate-in-flight) and {@link VoicePlanUsageService} (monthly voice-minute quota)
 * before ever reaching {@link TelephonyProvider}.
 */
@Service
public class OutboundCallService {

    private static final Logger log = LoggerFactory.getLogger(OutboundCallService.class);
    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final PlanLimitService planLimitService;
    private final VoicePlanUsageService voicePlanUsageService;
    private final OutboundCallPolicyService outboundCallPolicyService;
    private final OrganizationVoiceConnectionRepository connectionRepository;
    private final OutboundCallScheduleRepository scheduleRepository;
    private final VoiceSessionService voiceSessionService;
    private final TelephonyProvider telephonyProvider;
    private final String webhookBaseUrl;
    private final int retryDelayMinutes;
    private final TransactionTemplate transactionTemplate;

    public OutboundCallService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            PlanLimitService planLimitService,
            VoicePlanUsageService voicePlanUsageService,
            OutboundCallPolicyService outboundCallPolicyService,
            OrganizationVoiceConnectionRepository connectionRepository,
            OutboundCallScheduleRepository scheduleRepository,
            VoiceSessionService voiceSessionService,
            TelephonyProvider telephonyProvider,
            @Value("${TWILIO_WEBHOOK_BASE_URL:}") String webhookBaseUrl,
            @Value("${app.voice.outbound.retry-delay-minutes:60}") int retryDelayMinutes,
            PlatformTransactionManager transactionManager) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.planLimitService = planLimitService;
        this.voicePlanUsageService = voicePlanUsageService;
        this.outboundCallPolicyService = outboundCallPolicyService;
        this.connectionRepository = connectionRepository;
        this.scheduleRepository = scheduleRepository;
        this.voiceSessionService = voiceSessionService;
        this.telephonyProvider = telephonyProvider;
        this.webhookBaseUrl = webhookBaseUrl;
        this.retryDelayMinutes = retryDelayMinutes;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public OutboundCallSchedule schedule(
            UUID organizationId, Long callerId, UUID agentId, String phoneNumber, String customerIdentity,
            OutboundCallPurpose purpose, LocalDateTime scheduledAt, String timezone, UUID relatedLeadId, UUID relatedAppointmentId) {
        requireManage(organizationId, callerId);
        requireSameOrganizationAgent(organizationId, agentId);
        return scheduleInternal(organizationId, agentId, phoneNumber, customerIdentity, purpose, scheduledAt, timezone, relatedLeadId, relatedAppointmentId);
    }

    /**
     * The trusted, system-triggered twin of {@link #schedule} -- used by {@code
     * com.aiagent.platform.journey.JourneyActionExecutor} for a journey-initiated call, which has
     * no human {@code callerId} to check RBAC against (mirrors {@code LeadCaptureTool} calling
     * {@code LeadService#captureLead} directly, bypassing the RBAC-gated human entry point,
     * because the caller is itself an already-trusted internal system, not an HTTP request acting
     * on a user's behalf). Still runs every tenant/plan safety check {@link #schedule} does
     * (same-organization agent, {@link BillingCapability#VOICE}) -- only the RBAC permission
     * check is skipped, since RBAC governs human actions, not internal automation (see the phase's
     * own explicit "queued action must be revalidated at execution time" requirement, which is
     * exactly why the caller is expected to call this fresh rather than caching entitlement).
     */
    public OutboundCallSchedule scheduleSystemTriggered(
            UUID organizationId, UUID agentId, String phoneNumber, String customerIdentity,
            OutboundCallPurpose purpose, LocalDateTime scheduledAt, String timezone, UUID relatedLeadId, UUID relatedAppointmentId) {
        requireSameOrganizationAgent(organizationId, agentId);
        return scheduleInternal(organizationId, agentId, phoneNumber, customerIdentity, purpose, scheduledAt, timezone, relatedLeadId, relatedAppointmentId);
    }

    private OutboundCallSchedule scheduleInternal(
            UUID organizationId, UUID agentId, String phoneNumber, String customerIdentity,
            OutboundCallPurpose purpose, LocalDateTime scheduledAt, String timezone, UUID relatedLeadId, UUID relatedAppointmentId) {
        planLimitService.requireCapability(organizationId, BillingCapability.VOICE);

        return transactionTemplate.execute(status -> {
            OutboundCallSchedule schedule = new OutboundCallSchedule();
            schedule.setOrganizationId(organizationId);
            schedule.setAgentId(agentId);
            schedule.setPhoneNumber(phoneNumber);
            schedule.setCustomerIdentity(customerIdentity);
            schedule.setPurpose(purpose);
            schedule.setScheduledAt(scheduledAt);
            schedule.setTimezone(timezone == null || timezone.isBlank() ? "UTC" : timezone);
            schedule.setStatus(OutboundCallScheduleStatus.SCHEDULED);
            schedule.setRelatedLeadId(relatedLeadId);
            schedule.setRelatedAppointmentId(relatedAppointmentId);
            return scheduleRepository.save(schedule);
        });
    }

    /** "Call Now" -- schedules and immediately processes in one step, sharing the exact same attempt path {@link OutboundCallScheduler} uses for a due schedule. */
    public OutboundCallSchedule callNow(
            UUID organizationId, Long callerId, UUID agentId, String phoneNumber, String customerIdentity, OutboundCallPurpose purpose) {
        OutboundCallSchedule schedule = schedule(organizationId, callerId, agentId, phoneNumber, customerIdentity, purpose, LocalDateTime.now(), "UTC", null, null);
        attemptCall(schedule);
        return schedule;
    }

    public void cancel(UUID organizationId, Long callerId, UUID scheduleId) {
        requireManage(organizationId, callerId);
        transactionTemplate.executeWithoutResult(status -> {
            OutboundCallSchedule schedule = scheduleRepository.findByIdAndOrganizationId(scheduleId, organizationId)
                    .orElseThrow(() -> new IllegalArgumentException("Schedule not found"));
            if (schedule.getStatus() == OutboundCallScheduleStatus.SCHEDULED || schedule.getStatus() == OutboundCallScheduleStatus.RETRY_PENDING) {
                schedule.setStatus(OutboundCallScheduleStatus.CANCELED);
                scheduleRepository.save(schedule);
            }
        });
    }

    public Page<OutboundCallSchedule> listSchedules(UUID organizationId, Long callerId, Pageable pageable) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return scheduleRepository.findByOrganizationIdOrderByScheduledAtDesc(organizationId, pageable);
    }

    /** Called by {@link OutboundCallScheduler} for every due row -- re-validates every safeguard fresh (policy may have changed, or the number may have opted out, since the schedule was created). */
    void attemptCall(OutboundCallSchedule schedule) {
        try {
            Optional<OrganizationVoiceConnection> connection = connectionRepository.findByOrganizationId(schedule.getOrganizationId());
            if (connection.isEmpty() || connection.get().getStatus() != VoiceConnectionStatus.CONNECTED || connection.get().getPhoneNumber() == null) {
                markFailed(schedule, "No active voice connection for this organization");
                return;
            }
            if (!voicePlanUsageService.hasMinutesRemaining(schedule.getOrganizationId())) {
                markFailed(schedule, "Monthly voice-minute quota exhausted");
                return;
            }
            outboundCallPolicyService.requireCallAllowedNow(schedule.getOrganizationId(), schedule.getPhoneNumber(), schedule.getTimezone());

            markProcessing(schedule);
            String answerUrl = webhookBaseUrl + "/api/public/voice/outbound-connected?scheduleId=" + schedule.getId();
            String statusUrl = webhookBaseUrl + "/api/public/voice/status";
            TelephonyCallResult result = telephonyProvider.initiateOutboundCall(
                    schedule.getPhoneNumber(), connection.get().getPhoneNumber(), answerUrl, statusUrl);

            if (!result.success()) {
                markRetryOrFail(schedule, result.safeFailureReason());
                return;
            }
            VoiceSession session = voiceSessionService.createOutboundSession(
                    schedule.getOrganizationId(), schedule.getAgentId(), schedule.getPhoneNumber(), result.externalCallId(), null);
            linkSession(schedule, session.getId());
        } catch (DoNotCallException | OutboundCallPolicyViolationException ex) {
            markRetryOrFail(schedule, ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("Outbound call attempt failed scheduleId={}", schedule.getId(), ex);
            markRetryOrFail(schedule, "Unexpected error placing the call");
        }
    }

    private void markProcessing(OutboundCallSchedule schedule) {
        transactionTemplate.executeWithoutResult(status -> {
            schedule.setStatus(OutboundCallScheduleStatus.PROCESSING);
            schedule.setAttempts(schedule.getAttempts() + 1);
            schedule.setLastAttemptAt(LocalDateTime.now());
            scheduleRepository.save(schedule);
        });
    }

    private void linkSession(OutboundCallSchedule schedule, UUID voiceSessionId) {
        transactionTemplate.executeWithoutResult(status -> {
            schedule.setVoiceSessionId(voiceSessionId);
            scheduleRepository.save(schedule);
        });
    }

    private void markFailed(OutboundCallSchedule schedule, String reason) {
        log.warn("Outbound call schedule failed scheduleId={} reason={}", schedule.getId(), reason);
        transactionTemplate.executeWithoutResult(status -> {
            schedule.setStatus(OutboundCallScheduleStatus.FAILED);
            scheduleRepository.save(schedule);
        });
    }

    private void markRetryOrFail(OutboundCallSchedule schedule, String reason) {
        transactionTemplate.executeWithoutResult(status -> {
            if (schedule.getAttempts() >= schedule.getMaxAttempts()) {
                schedule.setStatus(OutboundCallScheduleStatus.FAILED);
            } else {
                schedule.setStatus(OutboundCallScheduleStatus.RETRY_PENDING);
                schedule.setScheduledAt(LocalDateTime.now().plusMinutes(retryDelayMinutes));
            }
            scheduleRepository.save(schedule);
        });
        log.warn("Outbound call schedule will retry or fail scheduleId={} attempts={} reason={}", schedule.getId(), schedule.getAttempts(), reason);
    }

    private void requireSameOrganizationAgent(UUID organizationId, UUID agentId) {
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(InvalidVoiceAgentAssignmentException::new);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
