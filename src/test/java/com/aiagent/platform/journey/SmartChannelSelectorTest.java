package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Pure unit test -- no Spring context. Proves {@link SmartChannelSelector}'s deterministic,
 * configuration-driven weighted scoring, using the library's own defaults (source=3,
 * preference=4, responseRate=5, recency=2, actionFit=2, decay=14 days).
 */
class SmartChannelSelectorTest {

    private final SmartChannelSelector selector = new SmartChannelSelector(3, 4, 5, 2, 2, 14);

    private CustomerChannelIdentity identity(int messagesSent, int repliesReceived, LocalDateTime lastReplyAt) {
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setMessagesSent(messagesSent);
        identity.setRepliesReceived(repliesReceived);
        identity.setLastReplyAt(lastReplyAt);
        return identity;
    }

    @Test
    void aChannelMatchingTheSourceChannelIsPreferredOverOneWithNoSignalAtAll() {
        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), Map.of(), ConversationChannel.WHATSAPP, null, null);
        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.WHATSAPP);
    }

    @Test
    void customerPreferenceOutweighsSourceChannelWhenBothAreEligible() {
        // preference weight (4) > source weight (3), so INSTAGRAM should win despite WHATSAPP being the source.
        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM),
                Map.of(),
                ConversationChannel.WHATSAPP,
                ConversationChannel.INSTAGRAM,
                null);
        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
    }

    @Test
    void aHigherResponseRateWinsWhenNeitherChannelMatchesSourceOrPreference() {
        Map<ConversationChannel, CustomerChannelIdentity> identities = new LinkedHashMap<>();
        identities.put(ConversationChannel.WHATSAPP, identity(10, 1, null)); // 10% response rate
        identities.put(ConversationChannel.INSTAGRAM, identity(10, 8, null)); // 80% response rate

        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), identities, ConversationChannel.VOICE, null, null);

        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
    }

    @Test
    void zeroMessagesSentIsTreatedAsUnknownNeverAsAZeroPercentPenalty() {
        Map<ConversationChannel, CustomerChannelIdentity> identities = new LinkedHashMap<>();
        identities.put(ConversationChannel.WHATSAPP, identity(0, 0, null)); // never messaged -- UNKNOWN, not 0%
        identities.put(ConversationChannel.INSTAGRAM, identity(5, 1, null)); // 20% response rate

        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), identities, ConversationChannel.VOICE, null, null);

        // INSTAGRAM has an actual positive signal; WHATSAPP contributes nothing (not a penalty) -- INSTAGRAM should win.
        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
    }

    @Test
    void aMoreRecentReplyScoresHigherThanAStaleOneUnderTheDecayWindow() {
        Map<ConversationChannel, CustomerChannelIdentity> identities = new LinkedHashMap<>();
        identities.put(ConversationChannel.WHATSAPP, identity(0, 0, LocalDateTime.now().minusDays(1)));
        identities.put(ConversationChannel.INSTAGRAM, identity(0, 0, LocalDateTime.now().minusDays(13)));

        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), identities, ConversationChannel.VOICE, null, null);

        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.WHATSAPP);
    }

    @Test
    void actionHintUrgentFavorsVoiceVisualFavorsInstagramReminderFavorsWhatsapp() {
        assertThat(selector.select(List.of(ConversationChannel.VOICE, ConversationChannel.WHATSAPP), Map.of(), null, null, ActionHint.URGENT).selectedChannel())
                .isEqualTo(ConversationChannel.VOICE);
        assertThat(selector.select(List.of(ConversationChannel.INSTAGRAM, ConversationChannel.WHATSAPP), Map.of(), null, null, ActionHint.VISUAL).selectedChannel())
                .isEqualTo(ConversationChannel.INSTAGRAM);
        assertThat(selector.select(List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), Map.of(), null, null, ActionHint.REMINDER).selectedChannel())
                .isEqualTo(ConversationChannel.WHATSAPP);
    }

    @Test
    void aSingleEligibleChannelIsAlwaysSelectedRegardlessOfScore() {
        SmartChannelSelection selection = selector.select(List.of(ConversationChannel.INSTAGRAM), Map.of(), ConversationChannel.WHATSAPP, null, null);
        assertThat(selection.selectedChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
    }

    @Test
    void selectionReasonNamesTheWinnerAndTheRunnerUp() {
        SmartChannelSelection selection = selector.select(
                List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM), Map.of(), ConversationChannel.WHATSAPP, null, null);
        assertThat(selection.reason()).contains("WHATSAPP").contains("next best");
    }

    @Test
    void selectRejectsAnEmptyCandidateList() {
        assertThatThrownBy(() -> selector.select(List.of(), Map.of(), null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
