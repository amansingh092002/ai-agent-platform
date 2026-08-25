package com.aiagent.platform.voice;

/** The business reason an outbound call was scheduled -- display/reporting metadata only; never changes how {@code VoiceChatService}/{@code AgentRuntime} process the call itself (the agent's own configured instructions decide what to actually say). */
public enum OutboundCallPurpose {
    MANUAL,
    LEAD_QUALIFICATION,
    FOLLOW_UP,
    REMINDER,
    APPOINTMENT_REMINDER,
    FEEDBACK,
    RE_ENGAGEMENT
}
