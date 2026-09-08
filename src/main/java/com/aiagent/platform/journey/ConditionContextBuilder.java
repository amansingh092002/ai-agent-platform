package com.aiagent.platform.journey;

import com.aiagent.platform.appointment.Appointment;
import com.aiagent.platform.appointment.AppointmentRepository;
import com.aiagent.platform.appointment.AppointmentStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.guardrail.EffectiveGuardrailPolicy;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.GuardrailPolicyResolver;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.lead.LeadStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds a {@link ConditionContext} for one {@code CONDITION} step evaluation, reading ONLY
 * already-trusted backend records -- the customer's own resolved channel identities, the linked
 * {@code Lead}/{@code Appointment} rows, the execution's own fields, and the same {@code
 * GuardrailPolicyResolver}/{@code ChannelEntitlementResolver} every outbound action already uses.
 * Never reads LLM output, message content, or anything the customer typed -- see {@link
 * ConditionField}'s Javadoc for why this whitelist exists at all.
 */
@Service
public class ConditionContextBuilder {

    private final CustomerIdentityService customerIdentityService;
    private final LeadRepository leadRepository;
    private final AppointmentRepository appointmentRepository;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final GuardrailPolicyResolver guardrailPolicyResolver;
    private final GuardrailEngine guardrailEngine;
    private final ChannelEntitlementResolver entitlementResolver;

    public ConditionContextBuilder(
            CustomerIdentityService customerIdentityService,
            LeadRepository leadRepository,
            AppointmentRepository appointmentRepository,
            JourneyActionAttemptRepository actionAttemptRepository,
            GuardrailPolicyResolver guardrailPolicyResolver,
            GuardrailEngine guardrailEngine,
            ChannelEntitlementResolver entitlementResolver) {
        this.customerIdentityService = customerIdentityService;
        this.leadRepository = leadRepository;
        this.appointmentRepository = appointmentRepository;
        this.actionAttemptRepository = actionAttemptRepository;
        this.guardrailPolicyResolver = guardrailPolicyResolver;
        this.guardrailEngine = guardrailEngine;
        this.entitlementResolver = entitlementResolver;
    }

    @Transactional(readOnly = true)
    public ConditionContext build(JourneyExecution execution, JourneyStepSnapshot step) {
        UUID organizationId = execution.getOrganizationId();
        UUID customerId = execution.getCustomerId();

        List<CustomerChannelIdentity> identities =
                customerId == null ? List.of() : customerIdentityService.listIdentities(organizationId, customerId);
        boolean optedOut = identities.stream()
                .filter(i -> i.getChannel() == execution.getSourceChannel())
                .findFirst()
                .map(CustomerChannelIdentity::isOptedOut)
                .orElse(false);
        boolean hasWhatsapp = identities.stream().anyMatch(i -> i.getChannel() == ConversationChannel.WHATSAPP);
        boolean hasPhone = identities.stream().anyMatch(i -> i.getChannel() == ConversationChannel.VOICE);
        boolean hasInstagram = identities.stream().anyMatch(i -> i.getChannel() == ConversationChannel.INSTAGRAM);

        LeadStatus leadStatus = execution.getLeadId() == null
                ? null
                : leadRepository.findByIdAndOrganizationId(execution.getLeadId(), organizationId).map(Lead::getStatus).orElse(null);

        Appointment appointment = customerId == null
                ? null
                : appointmentRepository.findTopByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(organizationId, customerId).orElse(null);
        AppointmentStatus appointmentStatus = appointment == null ? null : appointment.getStatus();
        LocalDateTime appointmentScheduledAt = appointment == null ? null : toLocalDateTime(appointment.getStartTime());

        JourneyActionAttempt lastAttempt = actionAttemptRepository.findTopByExecutionIdOrderByCreatedAtDesc(execution.getId()).orElse(null);
        ConversationChannel lastInteractionChannel = lastAttempt == null ? null : lastAttempt.getSelectedChannel();
        LocalDateTime lastInteractionAt = lastAttempt == null ? null : lastAttempt.getCreatedAt();
        LocalDateTime lastReplyAt = execution.getLastCustomerReplyAt();
        String lastInteractionDirection = lastInteractionDirection(lastReplyAt, lastInteractionAt);

        EffectiveGuardrailPolicy policy = guardrailPolicyResolver.resolve(organizationId, execution.getAgentId());
        boolean withinBusinessHours = !policy.businessHoursEnabled() || guardrailEngine.isWithinBusinessHours(policy);

        Boolean channelAvailable = resolveChannelAvailable(execution, step, identities);

        return new ConditionContext(
                execution.getSourceChannel(),
                optedOut,
                hasWhatsapp,
                hasPhone,
                hasInstagram,
                leadStatus,
                execution.getStage(),
                execution.getAttemptCount(),
                appointmentStatus,
                appointmentScheduledAt,
                lastInteractionChannel,
                lastInteractionDirection,
                lastInteractionAt,
                lastReplyAt,
                withinBusinessHours,
                lastReplyAt != null,
                channelAvailable);
    }

    /** {@code null} means "neither has happened yet"; a reply strictly more recent than the last outbound attempt is {@code INBOUND}, otherwise {@code OUTBOUND}. */
    private String lastInteractionDirection(LocalDateTime lastReplyAt, LocalDateTime lastInteractionAt) {
        if (lastReplyAt != null && (lastInteractionAt == null || lastReplyAt.isAfter(lastInteractionAt))) {
            return "INBOUND";
        }
        if (lastInteractionAt != null) {
            return "OUTBOUND";
        }
        return null;
    }

    private Boolean resolveChannelAvailable(JourneyExecution execution, JourneyStepSnapshot step, List<CustomerChannelIdentity> identities) {
        if (step.conditionField() != ConditionField.CHANNEL_AVAILABLE || step.conditionValue() == null) {
            return null;
        }
        ConversationChannel channel;
        try {
            channel = ConversationChannel.valueOf(step.conditionValue().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return false;
        }
        CustomerChannelIdentity identity = identities.stream().filter(i -> i.getChannel() == channel).findFirst().orElse(null);
        return entitlementResolver.resolve(execution.getOrganizationId(), execution.getAgentId(), channel, identity).isAvailable();
    }

    private LocalDateTime toLocalDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
