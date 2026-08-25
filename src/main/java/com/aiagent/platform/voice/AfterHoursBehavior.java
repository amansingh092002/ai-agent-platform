package com.aiagent.platform.voice;

/** What an inbound call outside {@code AgentVoiceConfig}'s configured business hours should do -- resolved entirely server-side from agent configuration, never influenced by caller-supplied content. */
public enum AfterHoursBehavior {
    VOICEMAIL_MESSAGE,
    TRANSFER,
    END_CALL
}
