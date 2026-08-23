package com.aiagent.platform.knowledge;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * A plain many-to-many association between one {@link com.aiagent.platform.agent.Agent} and one
 * {@link KnowledgeBase} -- an agent may use zero, one, or many knowledge bases; a knowledge base
 * may be reused by multiple agents in the same organization. No extra attributes beyond the
 * association itself yet, so a composite key ({@code agent_id}, {@code knowledge_base_id}) is
 * both this table's identity and its uniqueness guarantee -- see {@link AgentKnowledgeBaseId}.
 *
 * <p>Both sides of this association are always verified to belong to the SAME organization
 * before being linked -- see {@code AgentKnowledgeBaseService} -- an agent from one organization
 * must never be attachable to another organization's knowledge base.
 */
@Entity
@Table(name = "agent_knowledge_bases")
@IdClass(AgentKnowledgeBaseId.class)
@EntityListeners(AuditingEntityListener.class)
public class AgentKnowledgeBase {

    @Id
    @Column(name = "agent_id")
    private UUID agentId;

    @Id
    @Column(name = "knowledge_base_id")
    private UUID knowledgeBaseId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public AgentKnowledgeBase() {
    }

    public AgentKnowledgeBase(UUID agentId, UUID knowledgeBaseId) {
        this.agentId = agentId;
        this.knowledgeBaseId = knowledgeBaseId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public UUID getKnowledgeBaseId() {
        return knowledgeBaseId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
