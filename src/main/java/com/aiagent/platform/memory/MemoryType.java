package com.aiagent.platform.memory;

/**
 * A controlled, closed set of durable-fact categories -- deliberately NOT an arbitrary
 * user/model-defined string in V1 (see {@code SaveMemoryTool}'s Javadoc), so every stored memory
 * is at least coarsely classifiable for display and future filtering.
 */
public enum MemoryType {
    PREFERENCE,
    REQUIREMENT,
    PROFILE,
    CONTEXT,
    APPOINTMENT_PREFERENCE
}
