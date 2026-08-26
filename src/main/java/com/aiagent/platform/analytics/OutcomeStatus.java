package com.aiagent.platform.analytics;

/** Business-outcome status -- never conflated with an LLM/tool execution status (see the phase's own explicit distinction). */
public enum OutcomeStatus {
    SUCCESS,
    FAILED,
    CANCELED
}
