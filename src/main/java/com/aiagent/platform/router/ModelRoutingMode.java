package com.aiagent.platform.router;

/**
 * Per-agent routing mode -- see {@code Agent#getModelRoutingMode()}. {@link #FIXED} is the
 * default for every agent (including every agent created before this phase, via the V27
 * migration's {@code DEFAULT 'FIXED'}) and preserves this codebase's pre-Phase-N behavior
 * EXACTLY: the agent's own configured {@code provider}/{@code model} is always used, and {@code
 * ModelRouter} never substitutes anything else (see its Javadoc's "never silently override
 * explicit customer configuration" rule). {@link #AUTO} opts an agent into deterministic,
 * signal-based tier selection.
 */
public enum ModelRoutingMode {
    FIXED,
    AUTO
}
