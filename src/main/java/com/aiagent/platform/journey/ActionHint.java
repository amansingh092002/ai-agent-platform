package com.aiagent.platform.journey;

/** Section 26's action-aware selection signal -- a small, optional, author-set hint about what kind of outreach a {@code SEND_MESSAGE} step is, used only as one minor scoring input by {@code SmartChannelSelector}. {@code null}/{@code GENERIC} applies no bonus. */
public enum ActionHint {
    GENERIC,
    URGENT,
    VISUAL,
    REMINDER
}
