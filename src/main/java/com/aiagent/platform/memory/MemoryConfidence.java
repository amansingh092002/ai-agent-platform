package com.aiagent.platform.memory;

/** How directly a stored value traces back to something the customer actually said. Every V1 memory is created from a direct tool call the model made after reading the customer's own message, so {@link #HIGH} is the only value ever produced today -- kept as a real, queryable field so a future lower-confidence inference path (summarized/paraphrased, not a direct statement) does not require a schema change. */
public enum MemoryConfidence {
    HIGH,
    MEDIUM,
    LOW
}
