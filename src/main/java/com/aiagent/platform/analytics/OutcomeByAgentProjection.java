package com.aiagent.platform.analytics;

import java.util.UUID;

/** Spring Data interface projection for {@link OutcomeEventRepository#countByOutcomeTypeAndAgent}. */
public interface OutcomeByAgentProjection {

    UUID getAgentId();

    OutcomeType getOutcomeType();

    long getCount();
}
