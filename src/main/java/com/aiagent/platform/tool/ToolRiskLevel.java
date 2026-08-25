package com.aiagent.platform.tool;

/**
 * A basic risk classification for a {@link Tool}, set by its own implementation, never derived
 * from anything an LLM or a caller supplies. Purely metadata in this phase (surfaced to the
 * admin UI so an organization can make an informed enable/disable decision) -- no enforcement
 * behavior is attached to it yet. A future phase can use this to drive a real policy decision
 * (auto-execute / require human approval / deny) without changing this enum.
 */
public enum ToolRiskLevel {
    /** Never mutates state -- e.g. {@code search_knowledge_base}. */
    READ_ONLY,
    /** Mutates state, but low-stakes and easily corrected -- e.g. {@code capture_lead}. */
    LOW_RISK,
    /** Mutates state in a way that is costlier to reverse or carries real business impact -- e.g. {@code book_appointment}. */
    HIGH_RISK
}
