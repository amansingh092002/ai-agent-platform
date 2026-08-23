package com.aiagent.platform.llm;

/** Outcome of a single recorded LLM completion attempt. */
public enum UsageRequestStatus {
    SUCCESS,
    FAILURE,
    /**
     * A quota "reservation" row: inserted atomically (under the organization's quota-row lock)
     * the moment a request passes its quota check and BEFORE the provider is ever called, so a
     * concurrently-checking request immediately sees it counted -- this is what makes the
     * request-count limit race-free (see {@code LlmUsageGuard}). Always finalized to {@link
     * #SUCCESS} or {@link #FAILURE} once the provider call completes; a row that stays {@code
     * PENDING} indicates the process crashed/was killed between reserving and finalizing (a
     * known, accepted limitation -- see {@code LlmUsageGuard}'s class Javadoc).
     */
    PENDING
}
