package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.appointment.AppointmentStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.lead.LeadStatus;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * Pure unit test -- no Spring context, no database. Proves {@link ConditionEvaluator} is a
 * correct, deterministic, no-I/O function of {@code (field, operator, value, context)}, including
 * its documented "unknown data evaluates to false" convention (see that class's Javadoc).
 */
class ConditionEvaluatorTest {

    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    private ConditionContext context(
            ConversationChannel customerChannel, boolean optedOut, boolean hasWhatsapp, boolean hasPhone, boolean hasInstagram,
            LeadStatus leadStatus, CustomerJourneyStage stage, int attemptCount, AppointmentStatus appointmentStatus,
            LocalDateTime appointmentScheduledAt, ConversationChannel lastInteractionChannel, String lastInteractionDirection,
            LocalDateTime lastInteractionAt, LocalDateTime customerLastResponseAt, boolean businessHours, boolean replied, Boolean channelAvailable) {
        return new ConditionContext(
                customerChannel, optedOut, hasWhatsapp, hasPhone, hasInstagram, leadStatus, stage, attemptCount, appointmentStatus,
                appointmentScheduledAt, lastInteractionChannel, lastInteractionDirection, lastInteractionAt, customerLastResponseAt,
                businessHours, replied, channelAvailable);
    }

    private ConditionContext blankContext() {
        return context(null, false, false, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
    }

    @Test
    void equalsMatchesAnEnumFieldCaseInsensitively() {
        ConditionContext ctx = context(
                ConversationChannel.WHATSAPP, false, true, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_CHANNEL, ConditionOperator.EQUALS, "whatsapp", ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_CHANNEL, ConditionOperator.EQUALS, "INSTAGRAM", ctx)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_CHANNEL, ConditionOperator.NOT_EQUALS, "INSTAGRAM", ctx)).isTrue();
    }

    @Test
    void isTrueAndIsFalseReadBooleanFieldsDirectly() {
        ConditionContext ctx = context(
                null, true, false, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_OPTED_OUT, ConditionOperator.IS_TRUE, null, ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_OPTED_OUT, ConditionOperator.IS_FALSE, null, ctx)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_FALSE, null, ctx)).isTrue();
    }

    @Test
    void isPresentAndIsNotPresentReadNullness() {
        ConditionContext withLead = context(
                null, false, false, false, false, LeadStatus.QUALIFIED, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
        ConditionContext withoutLead = blankContext();

        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IS_PRESENT, null, withLead)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IS_NOT_PRESENT, null, withLead)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IS_PRESENT, null, withoutLead)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IS_NOT_PRESENT, null, withoutLead)).isTrue();
    }

    @Test
    void missingDataEvaluatesToFalseForEveryOperatorExceptIsNotPresent() {
        ConditionContext blank = blankContext();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.EQUALS, "QUALIFIED", blank)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.NOT_EQUALS, "QUALIFIED", blank)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IN, "QUALIFIED,NEW", blank)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.APPOINTMENT_SCHEDULED_AT, ConditionOperator.GREATER_THAN, "2026-01-01T00:00:00", blank)).isFalse();
    }

    @Test
    void greaterThanAndLessThanCompareIntegerFields() {
        ConditionContext ctx = context(
                null, false, false, false, false, null, CustomerJourneyStage.NEW, 3, null, null, null, null, null, null, true, false, null);
        assertThat(evaluator.evaluate(ConditionField.JOURNEY_ATTEMPT_COUNT, ConditionOperator.GREATER_THAN, "2", ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.JOURNEY_ATTEMPT_COUNT, ConditionOperator.GREATER_THAN, "3", ctx)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.JOURNEY_ATTEMPT_COUNT, ConditionOperator.GREATER_THAN_OR_EQUAL, "3", ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.JOURNEY_ATTEMPT_COUNT, ConditionOperator.LESS_THAN, "4", ctx)).isTrue();
    }

    @Test
    void greaterThanCompareDatetimeFields() {
        LocalDateTime scheduled = LocalDateTime.of(2026, 6, 1, 10, 0);
        ConditionContext ctx = context(
                null, false, false, false, false, null, CustomerJourneyStage.NEW, 0, AppointmentStatus.BOOKED, scheduled,
                null, null, null, null, true, false, null);
        assertThat(evaluator.evaluate(ConditionField.APPOINTMENT_SCHEDULED_AT, ConditionOperator.GREATER_THAN, "2026-01-01T00:00:00", ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.APPOINTMENT_SCHEDULED_AT, ConditionOperator.LESS_THAN, "2026-01-01T00:00:00", ctx)).isFalse();
    }

    @Test
    void inAndNotInMatchAgainstACommaSeparatedList() {
        ConditionContext ctx = context(
                null, false, false, false, false, LeadStatus.CONTACTED, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IN, "NEW, CONTACTED, QUALIFIED", ctx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.IN, "NEW, QUALIFIED", ctx)).isFalse();
        assertThat(evaluator.evaluate(ConditionField.LEAD_STATUS, ConditionOperator.NOT_IN, "NEW, QUALIFIED", ctx)).isTrue();
    }

    @Test
    void channelAvailableReadsThePrecomputedContextValueRatherThanPerformingItsOwnLookup() {
        ConditionContext availableCtx = context(
                null, false, false, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, true);
        ConditionContext unavailableCtx = context(
                null, false, false, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, false);
        assertThat(evaluator.evaluate(ConditionField.CHANNEL_AVAILABLE, ConditionOperator.IS_TRUE, "VOICE", availableCtx)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.CHANNEL_AVAILABLE, ConditionOperator.IS_TRUE, "VOICE", unavailableCtx)).isFalse();
    }

    @Test
    void customerRepliedReflectsWhetherALastCustomerReplyWasRecorded() {
        ConditionContext replied = context(
                null, false, false, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, LocalDateTime.now(), null, true, true, null);
        ConditionContext notReplied = blankContext();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_REPLIED, ConditionOperator.IS_TRUE, null, replied)).isTrue();
        assertThat(evaluator.evaluate(ConditionField.CUSTOMER_REPLIED, ConditionOperator.IS_TRUE, null, notReplied)).isFalse();
    }

    @Test
    void orderingOperatorsRejectNonNumericNonDatetimeFieldsRatherThanSilentlyReturningFalse() {
        ConditionContext ctx = context(
                ConversationChannel.WHATSAPP, false, true, false, false, null, CustomerJourneyStage.NEW, 0, null, null, null, null, null, null, true, false, null);
        assertThatThrownBy(() -> evaluator.evaluate(ConditionField.CUSTOMER_CHANNEL, ConditionOperator.GREATER_THAN, "INSTAGRAM", ctx))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
