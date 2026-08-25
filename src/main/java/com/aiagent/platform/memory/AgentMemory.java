package com.aiagent.platform.memory;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * One durable fact about a customer, scoped to a single organization and agent -- a separate
 * concern from {@code ConversationMessage} (short-term conversational transcript, see {@code
 * ChatService}'s Javadoc). Written exclusively through {@code SaveMemoryTool}/{@code
 * ForgetMemoryTool} (see {@code MemoryService}'s Javadoc for the upsert/conflict strategy), never
 * directly from a controller.
 *
 * <p>Uniquely identified by {@code (agentId, subjectType, subjectId, memoryType, key)} -- {@code
 * uq_agent_memories_subject_key} (see the migration) is the real, race-free guard behind {@link
 * MemoryService}'s check-then-upsert. {@link #value} is capped at 1000 characters at the column
 * level (and enforced earlier, with a clearer error, by {@code MemoryService}) -- a single fact
 * must never grow into an unbounded blob that blows the memory-context token budget on its own.
 */
@Entity
@Table(
        name = "agent_memories",
        uniqueConstraints = @UniqueConstraint(columnNames = {"agent_id", "subject_type", "subject_id", "memory_type", "key"}))
public class AgentMemory extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 30)
    private MemorySubjectType subjectType;

    @NotBlank
    @Size(max = 255)
    @Column(name = "subject_id", nullable = false, length = 255)
    private String subjectId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "memory_type", nullable = false, length = 30)
    private MemoryType memoryType;

    @NotBlank
    @Size(max = 100)
    @Column(name = "key", nullable = false, length = 100)
    private String key;

    @NotBlank
    @Size(max = 1000)
    @Column(name = "value", nullable = false, length = 1000)
    private String value;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 30)
    private MemorySource source;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "confidence", nullable = false, length = 20)
    private MemoryConfidence confidence;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public MemorySubjectType getSubjectType() {
        return subjectType;
    }

    public void setSubjectType(MemorySubjectType subjectType) {
        this.subjectType = subjectType;
    }

    public String getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(String subjectId) {
        this.subjectId = subjectId;
    }

    public MemoryType getMemoryType() {
        return memoryType;
    }

    public void setMemoryType(MemoryType memoryType) {
        this.memoryType = memoryType;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public MemorySource getSource() {
        return source;
    }

    public void setSource(MemorySource source) {
        this.source = source;
    }

    public MemoryConfidence getConfidence() {
        return confidence;
    }

    public void setConfidence(MemoryConfidence confidence) {
        this.confidence = confidence;
    }

    public Long getVersion() {
        return version;
    }
}
