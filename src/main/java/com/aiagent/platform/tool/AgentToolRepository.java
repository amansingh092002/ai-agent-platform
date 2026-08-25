package com.aiagent.platform.tool;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentToolRepository extends JpaRepository<AgentTool, UUID> {

    List<AgentTool> findByAgentId(UUID agentId);

    List<AgentTool> findByAgentIdAndEnabledTrue(UUID agentId);

    Optional<AgentTool> findByAgentIdAndToolName(UUID agentId, String toolName);

    void deleteByAgentId(UUID agentId);
}
