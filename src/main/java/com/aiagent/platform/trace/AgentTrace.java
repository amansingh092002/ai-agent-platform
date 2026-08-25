package com.aiagent.platform.trace;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.conversation.ConversationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * ONE execution-trace model for every channel and every execution mode -- {@link #channel} and
 * {@link #executionType} are plain metadata columns, never a per-channel subclass or a separate
 * {@code WebsiteTrace}/{@code WhatsAppTrace}/{@code VoiceTrace} table (see the phase's explicit
 * "single model" requirement). Written by {@code TraceRecorder} only -- observing {@code
 * AgentRuntime}/{@code ChatService}/{@code ApprovalService}/{@code RealtimeVoiceOrchestrator},
 * never by anything those classes' own business logic depends on for correctness (a trace write
 * failure must never fail the customer-facing response -- see {@code TraceRecorder}'s Javadoc).
 *
 * <p><strong>Tenant isolation:</strong> every read of this entity MUST go through {@link
 * AgentTraceRepository#findByIdAndOrganizationId} (or another organizationId-scoped query) --
 * never plain {@code findById}. A trace id alone is never sufficient authorization to view it.
 *
 * <p>{@link #estimatedCostUsd} is derived from the SAME {@code LlmPricingService} every other
 * cost figure in this codebase already uses -- never a second, duplicate cost-accounting system
 * -- and is {@code null} with {@link #costEstimated} {@code false} whenever pricing data for the
 * provider/model is not yet known (see {@code UnknownLlmPricingService}), never a fabricated
 * number.
 */
@Entity
@Table(name = "agent_traces")
public class AgentTrace extends BaseAuditableEntity {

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

    @Column(name = "conversation_id")
    private UUID conversationId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 30)
    private ConversationChannel channel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "execution_type", nullable = false, length = 30)
    private AgentTraceExecutionType executionType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private AgentTraceStatus status;

    @NotNull
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "request_id", length = 100)
    private String requestId;

    @Column(name = "total_input_tokens", nullable = false)
    private Integer totalInputTokens = 0;

    @Column(name = "total_output_tokens", nullable = false)
    private Integer totalOutputTokens = 0;

    @Column(name = "total_tokens", nullable = false)
    private Integer totalTokens = 0;

    @Column(name = "estimated_cost_usd", precision = 12, scale = 6)
    private BigDecimal estimatedCostUsd;

    @Column(name = "cost_estimated", nullable = false)
    private boolean costEstimated = false;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "error_message_safe", length = 500)
    private String errorMessageSafe;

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

    public ConversationChannel getChannel() {
        return channel;
    }

    public void setChannel(ConversationChannel channel) {
        this.channel = channel;
    }

    public AgentTraceExecutionType getExecutionType() {
        return executionType;
    }

    public void setExecutionType(AgentTraceExecutionType executionType) {
        this.executionType = executionType;
    }

    public AgentTraceStatus getStatus() {
        return status;
    }

    public void setStatus(AgentTraceStatus status) {
        this.status = status;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public Integer getTotalInputTokens() {
        return totalInputTokens;
    }

    public void setTotalInputTokens(Integer totalInputTokens) {
        this.totalInputTokens = totalInputTokens;
    }

    public Integer getTotalOutputTokens() {
        return totalOutputTokens;
    }

    public void setTotalOutputTokens(Integer totalOutputTokens) {
        this.totalOutputTokens = totalOutputTokens;
    }

    public Integer getTotalTokens() {
        return totalTokens;
    }

    public void setTotalTokens(Integer totalTokens) {
        this.totalTokens = totalTokens;
    }

    public BigDecimal getEstimatedCostUsd() {
        return estimatedCostUsd;
    }

    public void setEstimatedCostUsd(BigDecimal estimatedCostUsd) {
        this.estimatedCostUsd = estimatedCostUsd;
    }

    public boolean isCostEstimated() {
        return costEstimated;
    }

    public void setCostEstimated(boolean costEstimated) {
        this.costEstimated = costEstimated;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getErrorMessageSafe() {
        return errorMessageSafe;
    }

    public void setErrorMessageSafe(String errorMessageSafe) {
        this.errorMessageSafe = errorMessageSafe;
    }

    public Long getVersion() {
        return version;
    }
}
