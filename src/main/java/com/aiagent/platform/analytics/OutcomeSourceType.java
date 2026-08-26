package com.aiagent.platform.analytics;

/** Which authoritative domain table {@link OutcomeEvent#getSourceId()} actually points at -- never a second copy of that row's data (see the phase's own "must not become a second source of truth" rule). */
public enum OutcomeSourceType {
    LEAD,
    APPOINTMENT,
    VOICE_SESSION,
    CONVERSATION
}
