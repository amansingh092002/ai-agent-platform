package com.aiagent.platform.voice.dto;

import com.aiagent.platform.voice.CallDirection;
import com.aiagent.platform.voice.VoiceSession;
import com.aiagent.platform.voice.VoiceSessionStatus;
import java.time.LocalDateTime;
import java.util.UUID;

/** Never carries transcript content directly -- see the phase's own "do not expose raw sensitive audio/transcript data by default" requirement; {@link #transcriptAvailable} is a flag only, the dashboard fetches actual message content (if any) via the existing conversation-detail endpoint, same RBAC as every other conversation. */
public record VoiceSessionResponse(
        UUID id,
        UUID agentId,
        CallDirection direction,
        String phoneNumber,
        VoiceSessionStatus status,
        LocalDateTime startedAt,
        LocalDateTime endedAt,
        Integer durationSeconds,
        String outcome,
        UUID conversationId,
        boolean transcriptAvailable,
        String summary,
        boolean usedRealtimeVoice) {

    public static VoiceSessionResponse from(VoiceSession session) {
        return new VoiceSessionResponse(
                session.getId(), session.getAgentId(), session.getDirection(), session.getPhoneNumber(), session.getStatus(),
                session.getStartedAt(), session.getEndedAt(), session.getDurationSeconds(), session.getOutcome(),
                session.getConversationId(), session.isTranscriptStored() && session.getConversationId() != null, session.getSummary(),
                session.getRealtimeStatus() != null);
    }
}
