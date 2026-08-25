package com.aiagent.platform.memory.dto;

import com.aiagent.platform.memory.AgentMemory;
import com.aiagent.platform.memory.MemoryConfidence;
import com.aiagent.platform.memory.MemorySource;
import com.aiagent.platform.memory.MemoryType;
import java.time.LocalDateTime;
import java.util.UUID;

/** Deliberately excludes {@code subjectId}/{@code subjectType} -- the dashboard shows "what the agent remembers," not the underlying per-visitor identity plumbing (see the phase's own "keep the UI simple, don't expose internal metadata" direction). */
public record AgentMemoryResponse(
        UUID id,
        MemoryType memoryType,
        String key,
        String value,
        MemorySource source,
        MemoryConfidence confidence,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static AgentMemoryResponse from(AgentMemory memory) {
        return new AgentMemoryResponse(
                memory.getId(),
                memory.getMemoryType(),
                memory.getKey(),
                memory.getValue(),
                memory.getSource(),
                memory.getConfidence(),
                memory.getCreatedAt(),
                memory.getUpdatedAt());
    }
}
