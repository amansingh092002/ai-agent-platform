package com.aiagent.platform.analytics;

/** Spring Data interface projection for {@link OutcomeEventRepository#countByOutcomeType}. */
public interface OutcomeCountProjection {

    OutcomeType getOutcomeType();

    long getCount();
}
