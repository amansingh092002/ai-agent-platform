package com.aiagent.platform.journey;

import com.aiagent.platform.appointment.AppointmentStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.lead.LeadStatus;
import java.time.LocalDateTime;

/**
 * Everything a {@code CONDITION} step may branch on, resolved ONCE per evaluation by {@link
 * ConditionContextBuilder} from already-trusted backend records -- see {@link ConditionField}'s
 * Javadoc for the closed whitelist this exactly mirrors. The LLM never sees or produces any part
 * of this record; {@link ConditionEvaluator} never performs any I/O of its own, only reading the
 * values already resolved here.
 *
 * <p>{@code channelAvailableForConditionValue} is the ONE exception to "resolve everything
 * generically" -- {@link ConditionField#CHANNEL_AVAILABLE} needs a specific channel (named by the
 * step's own {@code conditionValue}) resolved through the real {@code ChannelEntitlementResolver},
 * so the builder resolves it directly for the step being evaluated rather than making the
 * evaluator perform that lookup itself.
 */
public record ConditionContext(
        ConversationChannel customerChannel,
        boolean customerOptedOut,
        boolean customerHasWhatsapp,
        boolean customerHasPhone,
        boolean customerHasInstagram,
        LeadStatus leadStatus,
        CustomerJourneyStage journeyStage,
        int journeyAttemptCount,
        AppointmentStatus appointmentStatus,
        LocalDateTime appointmentScheduledAt,
        ConversationChannel lastInteractionChannel,
        String lastInteractionDirection,
        LocalDateTime lastInteractionAt,
        LocalDateTime customerLastResponseAt,
        boolean currentTimeBusinessHours,
        boolean customerReplied,
        Boolean channelAvailableForConditionValue) {
}
