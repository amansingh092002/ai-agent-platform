package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Ranks the next-best channel among candidates {@link JourneyExecutionRunner} has ALREADY had
 * {@link ChannelEntitlementResolver} mark {@code AVAILABLE} -- this class structurally never sees
 * an ineligible channel, so it can never bypass entitlement/consent/subscription regardless of
 * what it computes (section 21's "smart selection must never override the entitlement boundary"
 * requirement is satisfied by this input shape, not by an extra check here).
 *
 * <p>Deterministic, configuration-driven weighted scoring (section 22) -- no LLM, no ML model, no
 * training. {@code score = sourceChannelMatch + customerPreferenceMatch + responseRate*weight +
 * recency*weight + actionFit}. Cost-aware scoring is explicitly out of scope for V1: this
 * codebase has no reliable per-channel cost data source to weight against (an honest, documented
 * limitation rather than a fabricated cost model).
 */
@Service
public class SmartChannelSelector {

    private final double sourceChannelWeight;
    private final double customerPreferenceWeight;
    private final double responseRateWeight;
    private final double recencyWeight;
    private final double actionFitWeight;
    private final long recencyDecayDays;

    public SmartChannelSelector(
            @Value("${app.journey.smart-channel.weights.source-channel-match:3}") double sourceChannelWeight,
            @Value("${app.journey.smart-channel.weights.customer-preference-match:4}") double customerPreferenceWeight,
            @Value("${app.journey.smart-channel.weights.response-rate:5}") double responseRateWeight,
            @Value("${app.journey.smart-channel.weights.recency:2}") double recencyWeight,
            @Value("${app.journey.smart-channel.weights.action-fit:2}") double actionFitWeight,
            @Value("${app.journey.smart-channel.recency-decay-days:14}") long recencyDecayDays) {
        this.sourceChannelWeight = sourceChannelWeight;
        this.customerPreferenceWeight = customerPreferenceWeight;
        this.responseRateWeight = responseRateWeight;
        this.recencyWeight = recencyWeight;
        this.actionFitWeight = actionFitWeight;
        this.recencyDecayDays = recencyDecayDays;
    }

    /**
     * @param eligibleChannels already entitlement-filtered candidates, in a stable, meaningful order (used only to break exact score ties deterministically)
     * @param identitiesByChannel each eligible channel's own {@link CustomerChannelIdentity}, when one exists (response-history/recency scoring input)
     * @param sourceChannel the execution's original source channel
     * @param customerPreferredChannel the customer's explicit stated preference, or {@code null}
     * @param actionHint the step's optional action-type hint, or {@code null}/{@code GENERIC}
     */
    public SmartChannelSelection select(
            List<ConversationChannel> eligibleChannels,
            Map<ConversationChannel, CustomerChannelIdentity> identitiesByChannel,
            ConversationChannel sourceChannel,
            ConversationChannel customerPreferredChannel,
            ActionHint actionHint) {
        if (eligibleChannels.isEmpty()) {
            throw new IllegalArgumentException("select() requires at least one eligible channel");
        }
        LocalDateTime now = LocalDateTime.now();
        List<SmartChannelScore> scores = new ArrayList<>();
        for (ConversationChannel channel : eligibleChannels) {
            scores.add(score(channel, identitiesByChannel.get(channel), sourceChannel, customerPreferredChannel, actionHint, now));
        }

        SmartChannelScore best = scores.get(0);
        for (SmartChannelScore candidate : scores) {
            if (candidate.score() > best.score()) {
                best = candidate;
            }
        }
        return new SmartChannelSelection(best.channel(), selectionReason(best, scores), scores);
    }

    private String selectionReason(SmartChannelScore winner, List<SmartChannelScore> allScores) {
        String base = String.format("%s selected (score %.1f): %s", winner.channel(), winner.score(), winner.explanation());
        return allScores.stream()
                .filter(s -> s.channel() != winner.channel())
                .max((a, b) -> Double.compare(a.score(), b.score()))
                .map(runnerUp -> base + String.format("; next best was %s (score %.1f)", runnerUp.channel(), runnerUp.score()))
                .orElse(base);
    }

    private SmartChannelScore score(
            ConversationChannel channel,
            CustomerChannelIdentity identity,
            ConversationChannel sourceChannel,
            ConversationChannel customerPreferredChannel,
            ActionHint actionHint,
            LocalDateTime now) {
        List<String> reasons = new ArrayList<>();
        double total = 0;

        if (channel == sourceChannel) {
            total += sourceChannelWeight;
            reasons.add("source channel");
        }
        if (customerPreferredChannel != null && channel == customerPreferredChannel) {
            total += customerPreferenceWeight;
            reasons.add("customer preference");
        }
        if (identity != null && identity.getMessagesSent() > 0) {
            double responseRate = (double) identity.getRepliesReceived() / identity.getMessagesSent();
            double contribution = responseRate * responseRateWeight;
            total += contribution;
            reasons.add(String.format("%.0f%% response rate", responseRate * 100));
        }
        if (identity != null && identity.getLastReplyAt() != null) {
            long daysSinceReply = Duration.between(identity.getLastReplyAt(), now).toDays();
            double decay = Math.max(0.0, 1.0 - ((double) daysSinceReply / recencyDecayDays));
            if (decay > 0) {
                total += decay * recencyWeight;
                reasons.add("recent reply");
            }
        }
        if (actionHint != null && actionFitsChannel(actionHint, channel)) {
            total += actionFitWeight;
            reasons.add(actionHint.name().toLowerCase() + " fit");
        }

        String explanation = reasons.isEmpty() ? "no distinguishing signal" : String.join(" + ", reasons);
        return new SmartChannelScore(channel, total, explanation);
    }

    private boolean actionFitsChannel(ActionHint hint, ConversationChannel channel) {
        return switch (hint) {
            case URGENT -> channel == ConversationChannel.VOICE;
            case VISUAL -> channel == ConversationChannel.INSTAGRAM;
            case REMINDER -> channel == ConversationChannel.WHATSAPP;
            case GENERIC -> false;
        };
    }
}
