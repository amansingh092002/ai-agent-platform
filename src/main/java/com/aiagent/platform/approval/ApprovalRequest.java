package com.aiagent.platform.approval;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A tool call paused by {@link com.aiagent.platform.tool.ToolPolicyEngine}'s {@code
 * REQUIRE_APPROVAL} decision, waiting for a human decision -- see {@code ApprovalService} for
 * the full lifecycle. {@link #getCreatedAt()} (inherited from {@link BaseAuditableEntity})
 * doubles as "requested at": an {@code ApprovalRequest} is only ever created at the moment it is
 * requested, so a separate column would be pure duplication.
 *
 * <p><strong>Resume checkpoint fields</strong> ({@link #workingMessagesJson}, {@link
 * #remainingToolCallsJson}, {@link #knowledgeContext}, {@link #toolCallsExecutedSoFar}, {@link
 * #loopIterationSoFar}) are internal to {@code AgentRuntime}'s paused tool-calling loop, not part
 * of the domain-level "approval" concept -- colocated here rather than in a separate table only
 * because they are always exactly 1:1 with one {@code ApprovalRequest} and share its lifecycle
 * completely (created together, read together once, never queried independently). See {@code
 * AgentRuntime#resume} for how they are used.
 *
 * <p>{@link #requestedArgumentsJson} is the tool call's arguments with any obviously
 * sensitive-looking field redacted (see {@code ApprovalService#redactSensitiveFields}) -- tool
 * arguments come from the LLM, not a real secret store, but this is defense in depth per the
 * phase's explicit "never store secrets in requestedArguments" requirement.
 */
@Entity
@Table(name = "approval_requests")
public class ApprovalRequest extends BaseAuditableEntity {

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
    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @NotBlank
    @Column(name = "tool_name", nullable = false, length = 150)
    private String toolName;

    @NotBlank
    @Column(name = "tool_call_id", nullable = false, length = 100)
    private String toolCallId;

    @Column(name = "requested_arguments_json", columnDefinition = "text")
    private String requestedArgumentsJson;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ApprovalStatus status;

    /** Always {@code "AI_AGENT"} in this phase -- every approval request today originates from the model during a chat turn, never a human-initiated action. A plain string (not a userId) so a future non-chat initiator doesn't need a schema change. */
    @NotBlank
    @Column(name = "initiated_by", nullable = false, length = 50)
    private String initiatedBy;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;

    @Column(name = "execution_result_json", columnDefinition = "text")
    private String executionResultJson;

    @Column(name = "executed_at")
    private LocalDateTime executedAt;

    @NotNull
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** Phase L, nullable: links back to the {@code AgentTrace} that paused for this approval -- see {@code ApprovalService#createApprovalRequest}. Plain UUID column, not a JPA relationship, matching this entity's own established convention for {@code organizationId}/{@code agentId}/{@code conversationId}. */
    @Column(name = "trace_id")
    private UUID traceId;

    @Column(name = "working_messages_json", columnDefinition = "text", nullable = false)
    private String workingMessagesJson;

    @Column(name = "remaining_tool_calls_json", columnDefinition = "text", nullable = false)
    private String remainingToolCallsJson;

    @Column(name = "knowledge_context", columnDefinition = "text")
    private String knowledgeContext;

    @Column(name = "memory_context", columnDefinition = "text")
    private String memoryContext;

    @Column(name = "tool_calls_executed_so_far", nullable = false)
    private Integer toolCallsExecutedSoFar;

    @Column(name = "loop_iteration_so_far", nullable = false)
    private Integer loopIterationSoFar;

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

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public void setToolCallId(String toolCallId) {
        this.toolCallId = toolCallId;
    }

    public String getRequestedArgumentsJson() {
        return requestedArgumentsJson;
    }

    public void setRequestedArgumentsJson(String requestedArgumentsJson) {
        this.requestedArgumentsJson = requestedArgumentsJson;
    }

    public ApprovalStatus getStatus() {
        return status;
    }

    public void setStatus(ApprovalStatus status) {
        this.status = status;
    }

    public String getInitiatedBy() {
        return initiatedBy;
    }

    public void setInitiatedBy(String initiatedBy) {
        this.initiatedBy = initiatedBy;
    }

    public Long getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(Long reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public LocalDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(LocalDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    public String getExecutionResultJson() {
        return executionResultJson;
    }

    public void setExecutionResultJson(String executionResultJson) {
        this.executionResultJson = executionResultJson;
    }

    public LocalDateTime getExecutedAt() {
        return executedAt;
    }

    public void setExecutedAt(LocalDateTime executedAt) {
        this.executedAt = executedAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public UUID getTraceId() {
        return traceId;
    }

    public void setTraceId(UUID traceId) {
        this.traceId = traceId;
    }

    public String getWorkingMessagesJson() {
        return workingMessagesJson;
    }

    public void setWorkingMessagesJson(String workingMessagesJson) {
        this.workingMessagesJson = workingMessagesJson;
    }

    public String getRemainingToolCallsJson() {
        return remainingToolCallsJson;
    }

    public void setRemainingToolCallsJson(String remainingToolCallsJson) {
        this.remainingToolCallsJson = remainingToolCallsJson;
    }

    public String getKnowledgeContext() {
        return knowledgeContext;
    }

    public void setKnowledgeContext(String knowledgeContext) {
        this.knowledgeContext = knowledgeContext;
    }

    public String getMemoryContext() {
        return memoryContext;
    }

    public void setMemoryContext(String memoryContext) {
        this.memoryContext = memoryContext;
    }

    public Integer getToolCallsExecutedSoFar() {
        return toolCallsExecutedSoFar;
    }

    public void setToolCallsExecutedSoFar(Integer toolCallsExecutedSoFar) {
        this.toolCallsExecutedSoFar = toolCallsExecutedSoFar;
    }

    public Integer getLoopIterationSoFar() {
        return loopIterationSoFar;
    }

    public void setLoopIterationSoFar(Integer loopIterationSoFar) {
        this.loopIterationSoFar = loopIterationSoFar;
    }

    public Long getVersion() {
        return version;
    }
}
