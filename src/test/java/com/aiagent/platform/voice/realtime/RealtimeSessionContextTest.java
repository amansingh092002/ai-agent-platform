package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.aiagent.platform.voice.RealtimeAudioState;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Covers the state-machine transition validation and turn-versioning (stale-response protection) requirements. */
class RealtimeSessionContextTest {

    private RealtimeSessionContext context() {
        return new RealtimeSessionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "CA123", mock(RealtimeAudioTransport.class));
    }

    @Test
    void startsInIdleState() {
        assertThat(context().getState()).isEqualTo(RealtimeAudioState.IDLE);
    }

    @Test
    void aValidTransitionSucceedsAndUpdatesState() {
        RealtimeSessionContext context = context();

        boolean result = context.transitionTo(RealtimeAudioState.LISTENING);

        assertThat(result).isTrue();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.LISTENING);
    }

    @Test
    void anInvalidTransitionIsRejectedSafelyAndStateIsUnchanged() {
        RealtimeSessionContext context = context();
        // IDLE -> SPEAKING is not a legal direct transition (must go through LISTENING/THINKING first).

        boolean result = context.transitionTo(RealtimeAudioState.SPEAKING);

        assertThat(result).isFalse();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.IDLE);
    }

    @Test
    void transitioningToTheSameStateIsATreatedAsANoOpNotAnError() {
        RealtimeSessionContext context = context();
        context.transitionTo(RealtimeAudioState.LISTENING);

        boolean result = context.transitionTo(RealtimeAudioState.LISTENING);

        assertThat(result).isTrue();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.LISTENING);
    }

    @Test
    void noTransitionsAreAllowedOutOfATerminalState() {
        RealtimeSessionContext context = context();
        context.transitionTo(RealtimeAudioState.ENDING);
        context.transitionTo(RealtimeAudioState.ENDED);

        assertThat(context.transitionTo(RealtimeAudioState.LISTENING)).isFalse();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.ENDED);
        assertThat(context.isTerminal()).isTrue();
    }

    @Test
    void aFullHappyPathConversationTurnTransitionsCleanly() {
        RealtimeSessionContext context = context();

        assertThat(context.transitionTo(RealtimeAudioState.LISTENING)).isTrue();
        assertThat(context.transitionTo(RealtimeAudioState.THINKING)).isTrue();
        assertThat(context.transitionTo(RealtimeAudioState.SPEAKING)).isTrue();
        assertThat(context.transitionTo(RealtimeAudioState.LISTENING)).isTrue();
    }

    @Test
    void listeningCanTransitionDirectlyToSpeakingForACannedResponseLikeTheGreeting() {
        RealtimeSessionContext context = context();
        context.transitionTo(RealtimeAudioState.LISTENING);

        assertThat(context.transitionTo(RealtimeAudioState.SPEAKING)).isTrue();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.SPEAKING);
    }

    @Test
    void bargeInFlowTransitionsThroughInterruptedBackToListening() {
        RealtimeSessionContext context = context();
        context.transitionTo(RealtimeAudioState.LISTENING);
        context.transitionTo(RealtimeAudioState.THINKING);
        context.transitionTo(RealtimeAudioState.SPEAKING);

        assertThat(context.transitionTo(RealtimeAudioState.INTERRUPTED)).isTrue();
        assertThat(context.transitionTo(RealtimeAudioState.LISTENING)).isTrue();
    }

    @Test
    void beginNewTurnStrictlyIncreasesTheTurnVersionEachTime() {
        RealtimeSessionContext context = context();

        int first = context.beginNewTurn();
        int second = context.beginNewTurn();
        int third = context.beginNewTurn();

        assertThat(first).isLessThan(second);
        assertThat(second).isLessThan(third);
    }

    @Test
    void isCurrentTurnIsTrueOnlyForTheLatestTurnId() {
        RealtimeSessionContext context = context();
        int firstTurn = context.beginNewTurn();
        int secondTurn = context.beginNewTurn();

        assertThat(context.isCurrentTurn(firstTurn)).isFalse();
        assertThat(context.isCurrentTurn(secondTurn)).isTrue();
    }

    @Test
    void repeatedInterruptionsEachInvalidateThePreviousTurn() {
        RealtimeSessionContext context = context();
        int turn1 = context.beginNewTurn();
        int turn2 = context.beginNewTurn(); // simulates a barge-in immediately invalidating turn1
        int turn3 = context.beginNewTurn(); // a second, rapid interruption invalidating turn2 too

        assertThat(context.isCurrentTurn(turn1)).isFalse();
        assertThat(context.isCurrentTurn(turn2)).isFalse();
        assertThat(context.isCurrentTurn(turn3)).isTrue();
    }
}
