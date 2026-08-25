package com.aiagent.platform.memory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentMemoryRepository extends JpaRepository<AgentMemory, UUID> {

    Optional<AgentMemory> findByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
            UUID agentId, MemorySubjectType subjectType, String subjectId, MemoryType memoryType, String key);

    /** Most-recently-updated first -- see {@code MemoryRetrievalService}'s Javadoc for why recency is V1's relevance signal. */
    List<AgentMemory> findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(
            UUID agentId, MemorySubjectType subjectType, String subjectId);

    List<AgentMemory> findByOrganizationIdAndAgentIdOrderByUpdatedAtDesc(UUID organizationId, UUID agentId);

    void deleteByAgentIdAndSubjectTypeAndSubjectId(UUID agentId, MemorySubjectType subjectType, String subjectId);

    void deleteByAgentIdAndSubjectTypeAndSubjectIdAndMemoryTypeAndKey(
            UUID agentId, MemorySubjectType subjectType, String subjectId, MemoryType memoryType, String key);
}
