package com.aiagent.platform.router;

/**
 * A deterministic, internal routing category -- never a permanent 1:1 mapping to one provider or
 * model (see {@code ModelCatalog}, which maps each tier to whichever configured models currently
 * belong to it). Ordinal order is meaningful: {@link #FAST} &lt; {@link #BALANCED} &lt; {@link
 * #PREMIUM}, used by {@code ModelRoutingPolicy} to clamp/escalate between tiers.
 *
 * <ul>
 *   <li>{@link #FAST}: simple FAQ-like requests, short deterministic answers, low-complexity, no
 *       tools/RAG/memory involved.
 *   <li>{@link #BALANCED}: normal customer support, moderate reasoning, common tool use, RAG or
 *       memory present.
 *   <li>{@link #PREMIUM}: complex reasoning, multi-step tool planning, ambiguous/high-value
 *       tasks, difficult grounded questions, multi-round recovery after a failure.
 * </ul>
 */
public enum ModelTier {
    FAST,
    BALANCED,
    PREMIUM
}
