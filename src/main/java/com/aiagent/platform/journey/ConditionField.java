package com.aiagent.platform.journey;

/**
 * The controlled, closed whitelist of fields a {@code CONDITION} step may branch on (section 5) --
 * every value here is resolved by {@link ConditionContextBuilder} from already-trusted backend
 * state (the customer's own resolved identities, the execution's own record, the domain's own
 * Lead/Appointment rows). There is no escape hatch to an arbitrary Java property path, a raw
 * database expression, or anything the LLM could ever influence -- see the phase's own explicit
 * "do not allow arbitrary Java property paths" / "organizationId, agentId, permissions, billing
 * internals, secrets" exclusion list, none of which appear here.
 */
public enum ConditionField {
    /** The execution's source channel (where the customer originally came from). */
    CUSTOMER_CHANNEL,
    /** Whether the customer has opted out on their source-channel identity. */
    CUSTOMER_OPTED_OUT,
    CUSTOMER_HAS_WHATSAPP,
    CUSTOMER_HAS_PHONE,
    CUSTOMER_HAS_INSTAGRAM,
    /** The linked {@code Lead}'s status, or absent if no lead is linked yet. */
    LEAD_STATUS,
    /** Identical value to {@link #CUSTOMER_CHANNEL} -- kept as a distinct, explicitly-named field since the phase spec lists both separately. */
    LEAD_SOURCE_CHANNEL,
    JOURNEY_STAGE,
    JOURNEY_ATTEMPT_COUNT,
    /** The customer's most recently created appointment's status, or absent if none exists. */
    APPOINTMENT_STATUS,
    APPOINTMENT_SCHEDULED_AT,
    /** The channel of the most recent {@code JourneyActionAttempt} for this execution, or absent if none has run yet. */
    LAST_INTERACTION_CHANNEL,
    /** {@code INBOUND} if the customer's last reply is more recent than the last outbound attempt, else {@code OUTBOUND}; absent if neither has happened. */
    LAST_INTERACTION_DIRECTION,
    LAST_INTERACTION_AT,
    CUSTOMER_LAST_RESPONSE_AT,
    /** Whether "now" (server time) falls within this organization/agent's configured business hours -- reuses {@code GuardrailEngine#isWithinBusinessHours} verbatim. */
    CURRENT_TIME_BUSINESS_HOURS,
    /** Requires {@code conditionValue} to name a {@link com.aiagent.platform.conversation.ConversationChannel} -- resolved via the same {@code ChannelEntitlementResolver} every outbound action already uses, never a second entitlement check. */
    CHANNEL_AVAILABLE,
    /** {@code true} once {@code JourneyExecution#getLastCustomerReplyAt()} is set -- see {@link JourneyExecutionRunner}'s Javadoc for how this interacts with the existing hard-cancellation-on-reply behavior. */
    CUSTOMER_REPLIED
}
