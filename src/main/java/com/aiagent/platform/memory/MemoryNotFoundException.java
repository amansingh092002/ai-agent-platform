package com.aiagent.platform.memory;

/** Thrown when a memory id doesn't exist, or exists but is scoped to a different organization/agent -- both cases are treated identically to a caller (never revealing which). */
public class MemoryNotFoundException extends RuntimeException {

    public MemoryNotFoundException() {
        super("Memory not found");
    }
}
