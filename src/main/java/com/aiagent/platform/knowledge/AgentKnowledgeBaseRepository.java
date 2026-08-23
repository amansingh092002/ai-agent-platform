package com.aiagent.platform.knowledge;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentKnowledgeBaseRepository extends JpaRepository<AgentKnowledgeBase, AgentKnowledgeBaseId> {

    List<AgentKnowledgeBase> findByAgentId(UUID agentId);

    void deleteByAgentId(UUID agentId);
}
