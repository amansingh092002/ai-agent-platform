package com.aiagent.platform.memory;

/** The outcome of {@link MemoryService#saveMemory} -- {@code previousValue} is {@code null} on a genuine first-time create, letting the caller (e.g. {@code SaveMemoryTool}) tell the model whether this created a new fact or updated an existing one, so it can optionally acknowledge the change back to the customer (see {@code MemoryService}'s Javadoc on the update strategy). */
public record MemoryUpsertResult(AgentMemory memory, boolean created, String previousValue) {
}
