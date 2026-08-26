package com.aiagent.platform.guardrail;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentGuardrailPolicyRepository extends JpaRepository<AgentGuardrailPolicy, UUID> {

    Optional<AgentGuardrailPolicy> findByAgentId(UUID agentId);
}
