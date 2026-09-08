package com.aiagent.platform.journey;

import java.time.LocalDateTime;
import java.util.Arrays;
import org.springframework.stereotype.Component;

/**
 * Pure, in-memory, no-I/O evaluation of one {@code (field, operator, value)} triple against an
 * already-built {@link ConditionContext} -- see {@link ConditionField}/{@link ConditionOperator}
 * for the closed whitelists this reads, and {@link ConditionContextBuilder} for where the context
 * itself comes from. Never touches a repository, never calls another service, never throws for a
 * missing value -- see {@link #apply}'s "unknown data evaluates to false" rule below.
 *
 * <p><strong>Unknown-data convention (deliberately conservative):</strong> other than {@code
 * IS_PRESENT}/{@code IS_NOT_PRESENT}, every operator evaluates to {@code false} when the field's
 * resolved value is {@code null} -- there is no lead, no appointment, no prior interaction, etc.
 * A condition step can never accidentally take its "true" branch off the back of missing data;
 * author a dedicated {@code IS_NOT_PRESENT} check first if the "nothing happened yet" case needs
 * its own branch.
 */
@Component
public class ConditionEvaluator {

    public boolean evaluate(ConditionField field, ConditionOperator operator, String value, ConditionContext context) {
        Object actual = resolve(field, context);
        return apply(operator, actual, value);
    }

    private Object resolve(ConditionField field, ConditionContext context) {
        return switch (field) {
            case CUSTOMER_CHANNEL -> context.customerChannel();
            case CUSTOMER_OPTED_OUT -> context.customerOptedOut();
            case CUSTOMER_HAS_WHATSAPP -> context.customerHasWhatsapp();
            case CUSTOMER_HAS_PHONE -> context.customerHasPhone();
            case CUSTOMER_HAS_INSTAGRAM -> context.customerHasInstagram();
            case LEAD_STATUS -> context.leadStatus();
            case LEAD_SOURCE_CHANNEL -> context.customerChannel();
            case JOURNEY_STAGE -> context.journeyStage();
            case JOURNEY_ATTEMPT_COUNT -> context.journeyAttemptCount();
            case APPOINTMENT_STATUS -> context.appointmentStatus();
            case APPOINTMENT_SCHEDULED_AT -> context.appointmentScheduledAt();
            case LAST_INTERACTION_CHANNEL -> context.lastInteractionChannel();
            case LAST_INTERACTION_DIRECTION -> context.lastInteractionDirection();
            case LAST_INTERACTION_AT -> context.lastInteractionAt();
            case CUSTOMER_LAST_RESPONSE_AT -> context.customerLastResponseAt();
            case CURRENT_TIME_BUSINESS_HOURS -> context.currentTimeBusinessHours();
            case CHANNEL_AVAILABLE -> context.channelAvailableForConditionValue() != null && context.channelAvailableForConditionValue();
            case CUSTOMER_REPLIED -> context.customerReplied();
        };
    }

    private boolean apply(ConditionOperator operator, Object actual, String rawValue) {
        if (operator == ConditionOperator.IS_PRESENT) {
            return actual != null;
        }
        if (operator == ConditionOperator.IS_NOT_PRESENT) {
            return actual == null;
        }
        if (actual == null) {
            return false;
        }
        return switch (operator) {
            case IS_TRUE -> Boolean.TRUE.equals(actual);
            case IS_FALSE -> Boolean.FALSE.equals(actual);
            case EQUALS -> tokenOf(actual).equalsIgnoreCase(trimmed(rawValue));
            case NOT_EQUALS -> !tokenOf(actual).equalsIgnoreCase(trimmed(rawValue));
            case GREATER_THAN -> compareOrdering(actual, rawValue) > 0;
            case LESS_THAN -> compareOrdering(actual, rawValue) < 0;
            case GREATER_THAN_OR_EQUAL -> compareOrdering(actual, rawValue) >= 0;
            case LESS_THAN_OR_EQUAL -> compareOrdering(actual, rawValue) <= 0;
            case IN -> containsToken(actual, rawValue);
            case NOT_IN -> !containsToken(actual, rawValue);
            case IS_PRESENT, IS_NOT_PRESENT -> throw new IllegalStateException("handled above");
        };
    }

    private int compareOrdering(Object actual, String rawValue) {
        if (actual instanceof Integer intValue) {
            return Integer.compare(intValue, Integer.parseInt(trimmed(rawValue)));
        }
        if (actual instanceof LocalDateTime dateTimeValue) {
            return dateTimeValue.compareTo(LocalDateTime.parse(trimmed(rawValue)));
        }
        throw new IllegalArgumentException("Ordering operators require a numeric or datetime field, got: " + actual.getClass());
    }

    private boolean containsToken(Object actual, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return false;
        }
        String token = tokenOf(actual);
        return Arrays.stream(rawValue.split(",")).map(String::trim).anyMatch(candidate -> candidate.equalsIgnoreCase(token));
    }

    private String tokenOf(Object actual) {
        return actual instanceof Enum<?> enumValue ? enumValue.name() : String.valueOf(actual);
    }

    private String trimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
