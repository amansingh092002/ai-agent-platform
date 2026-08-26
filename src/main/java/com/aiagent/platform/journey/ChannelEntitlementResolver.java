package com.aiagent.platform.journey;

import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.guardrail.EffectiveGuardrailPolicy;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.GuardrailPolicyResolver;
import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.instagram.OrganizationInstagramConnectionRepository;
import com.aiagent.platform.voice.OrganizationVoiceConnectionRepository;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * THE hard requirement of this phase (section 7/8): the single, authoritative answer to "may a
 * journey use this channel for this customer right now." Every check runs fresh, every single
 * time -- never cached, never trusted from journey-creation time (see sections 36-38's explicit
 * "revalidate at execution time" requirement) -- so a plan downgrade, a channel disconnect, or a
 * new opt-out recorded ten seconds ago is honored on the very next attempt.
 *
 * <p><strong>Existence of an address is never permission</strong> (the phase's own headline
 * example): a phone number existing on a {@link CustomerChannelIdentity} is necessary but never
 * sufficient for {@link ConversationChannel#VOICE} -- the organization must ALSO have {@link
 * BillingCapability#VOICE}, a {@code CONNECTED} voice number, and the identity must not be opted
 * out, before this method ever returns {@link ChannelAvailabilityAction#AVAILABLE}.
 *
 * <p><strong>Deliberately two-layered for {@code VOICE}:</strong> this resolver only performs the
 * CHEAP, channel-selection-time checks (capability, connection, reachability, opt-out, business
 * hours, this package's own rate limit) -- it does NOT duplicate {@code
 * OutboundCallPolicyService}'s deeper checks (do-not-call, concurrent-call ceiling, hourly/daily
 * call limits, quiet hours), since {@link JourneyActionExecutor} always routes an actual call
 * attempt through the existing {@code OutboundCallService}/{@code OutboundCallPolicyService}
 * pipeline, which remains the sole authority for whether a specific call may actually be placed
 * right now. A channel this resolver calls {@code AVAILABLE} can still be rejected by that deeper
 * check at the moment of dispatch -- that is by design, not a gap (see the phase's own "never
 * directly call Twilio from the journey engine" requirement, which this two-layer split satisfies
 * without duplicating Voice's own safeguards a second time).
 *
 * <p>{@code WEB} is never a valid proactive follow-up channel -- see {@link
 * ConversationChannel#WEB}'s Javadoc: a web visitor id has no durable, push-capable address this
 * application can proactively reach. This resolver always returns {@code NOT_REACHABLE} for it.
 */
@Service
public class ChannelEntitlementResolver {

    private static final Logger log = LoggerFactory.getLogger(ChannelEntitlementResolver.class);

    private final PlanLimitService planLimitService;
    private final OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository;
    private final OrganizationInstagramConnectionRepository instagramConnectionRepository;
    private final OrganizationVoiceConnectionRepository voiceConnectionRepository;
    private final CustomerIdentityService customerIdentityService;
    private final GuardrailPolicyResolver guardrailPolicyResolver;
    private final GuardrailEngine guardrailEngine;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final int maxActionsPerChannelPerHour;

    public ChannelEntitlementResolver(
            PlanLimitService planLimitService,
            OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository,
            OrganizationInstagramConnectionRepository instagramConnectionRepository,
            OrganizationVoiceConnectionRepository voiceConnectionRepository,
            CustomerIdentityService customerIdentityService,
            GuardrailPolicyResolver guardrailPolicyResolver,
            GuardrailEngine guardrailEngine,
            JourneyActionAttemptRepository actionAttemptRepository,
            @Value("${app.journey.rate-limit.max-actions-per-channel-per-hour:50}") int maxActionsPerChannelPerHour) {
        this.planLimitService = planLimitService;
        this.whatsAppConnectionRepository = whatsAppConnectionRepository;
        this.instagramConnectionRepository = instagramConnectionRepository;
        this.voiceConnectionRepository = voiceConnectionRepository;
        this.customerIdentityService = customerIdentityService;
        this.guardrailPolicyResolver = guardrailPolicyResolver;
        this.guardrailEngine = guardrailEngine;
        this.actionAttemptRepository = actionAttemptRepository;
        this.maxActionsPerChannelPerHour = maxActionsPerChannelPerHour;
    }

    @Transactional(readOnly = true)
    public ChannelAvailabilityDecision resolve(UUID organizationId, UUID agentId, ConversationChannel channel, CustomerChannelIdentity identity) {
        try {
            if (channel == ConversationChannel.WEB) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.NOT_REACHABLE, "WEB_NOT_PROACTIVELY_REACHABLE");
            }
            if (!planLimitService.isCapabilityEnabled(organizationId, capabilityFor(channel))) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.NOT_SUBSCRIBED, "NOT_SUBSCRIBED");
            }
            if (!isConnected(organizationId, channel)) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.NOT_CONNECTED, "NOT_CONNECTED");
            }
            if (identity == null || !identity.isReachable()) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.NOT_REACHABLE, "NOT_REACHABLE");
            }
            if (identity.isOptedOut() || customerIdentityService.isOptedOut(organizationId, channel, identity.getExternalIdentity())) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.OPTED_OUT, "OPTED_OUT");
            }
            if (isOutsideBusinessHours(organizationId, agentId)) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.OUTSIDE_BUSINESS_HOURS, "OUTSIDE_BUSINESS_HOURS");
            }
            if (isRateLimited(organizationId, channel)) {
                return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.RATE_LIMITED, "RATE_LIMITED");
            }
            return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.AVAILABLE, "SOURCE_ELIGIBLE");
        } catch (RuntimeException ex) {
            log.warn("Channel entitlement resolution failed organizationId={} channel={}", organizationId, channel, ex);
            return ChannelAvailabilityDecision.of(channel, ChannelAvailabilityAction.ERROR, "ERROR");
        }
    }

    private BillingCapability capabilityFor(ConversationChannel channel) {
        return switch (channel) {
            case WHATSAPP -> BillingCapability.WHATSAPP;
            case INSTAGRAM -> BillingCapability.INSTAGRAM;
            case VOICE -> BillingCapability.VOICE;
            case WEB -> throw new IllegalArgumentException("WEB has no billing capability -- handled before this is called");
        };
    }

    private boolean isConnected(UUID organizationId, ConversationChannel channel) {
        return switch (channel) {
            case WHATSAPP -> whatsAppConnectionRepository.findByOrganizationId(organizationId)
                    .map(c -> c.getStatus() == WhatsAppConnectionStatus.CONNECTED).orElse(false);
            case INSTAGRAM -> instagramConnectionRepository.findByOrganizationId(organizationId)
                    .map(c -> c.getStatus() == InstagramConnectionStatus.CONNECTED).orElse(false);
            case VOICE -> voiceConnectionRepository.findByOrganizationId(organizationId)
                    .map(c -> c.getStatus() == VoiceConnectionStatus.CONNECTED && c.getPhoneNumber() != null).orElse(false);
            case WEB -> false;
        };
    }

    private boolean isOutsideBusinessHours(UUID organizationId, UUID agentId) {
        EffectiveGuardrailPolicy policy = guardrailPolicyResolver.resolve(organizationId, agentId);
        return policy.businessHoursEnabled() && !guardrailEngine.isWithinBusinessHours(policy);
    }

    private boolean isRateLimited(UUID organizationId, ConversationChannel channel) {
        long recentSuccesses = actionAttemptRepository.countByOrganizationIdAndSelectedChannelAndOutcomeAndCreatedAtAfter(
                organizationId, channel, JourneyActionOutcome.SUCCESS, LocalDateTime.now().minusHours(1));
        return recentSuccesses >= maxActionsPerChannelPerHour;
    }
}
