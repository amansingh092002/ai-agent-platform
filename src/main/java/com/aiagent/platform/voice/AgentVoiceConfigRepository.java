package com.aiagent.platform.voice;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentVoiceConfigRepository extends JpaRepository<AgentVoiceConfig, UUID> {

    Optional<AgentVoiceConfig> findByAgentId(UUID agentId);
}
