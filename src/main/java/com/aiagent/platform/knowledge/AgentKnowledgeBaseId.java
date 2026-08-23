package com.aiagent.platform.knowledge;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Composite id class for {@link AgentKnowledgeBase}, required by {@code @IdClass}. */
public class AgentKnowledgeBaseId implements Serializable {

    private UUID agentId;
    private UUID knowledgeBaseId;

    public AgentKnowledgeBaseId() {
    }

    public AgentKnowledgeBaseId(UUID agentId, UUID knowledgeBaseId) {
        this.agentId = agentId;
        this.knowledgeBaseId = knowledgeBaseId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AgentKnowledgeBaseId that)) {
            return false;
        }
        return Objects.equals(agentId, that.agentId) && Objects.equals(knowledgeBaseId, that.knowledgeBaseId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(agentId, knowledgeBaseId);
    }
}
