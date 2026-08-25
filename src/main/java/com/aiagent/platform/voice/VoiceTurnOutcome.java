package com.aiagent.platform.voice;

import java.util.UUID;

/** What {@code VoiceWebhookController} should do next after one conversational turn -- see {@code VoiceChatService#handleTurn}. */
public record VoiceTurnOutcome(Kind kind, String speechText, UUID approvalId, String transferReason) {

    public enum Kind {
        /** Speak {@link #speechText} and continue listening for the next utterance. */
        CONTINUE,
        /** A tool call paused for human approval -- speak the generic pending message, then poll. */
        WAITING_FOR_APPROVAL,
        /** The agent requested a human handoff -- transfer the live call. */
        TRANSFER,
        /** End the call gracefully after speaking {@link #speechText}. */
        END_CALL
    }

    static VoiceTurnOutcome continueConversation(String speechText) {
        return new VoiceTurnOutcome(Kind.CONTINUE, speechText, null, null);
    }

    static VoiceTurnOutcome waitingForApproval(UUID approvalId, String speechText) {
        return new VoiceTurnOutcome(Kind.WAITING_FOR_APPROVAL, speechText, approvalId, null);
    }

    static VoiceTurnOutcome transfer(String reason) {
        return new VoiceTurnOutcome(Kind.TRANSFER, null, null, reason);
    }

    static VoiceTurnOutcome endCall(String speechText) {
        return new VoiceTurnOutcome(Kind.END_CALL, speechText, null, null);
    }
}
