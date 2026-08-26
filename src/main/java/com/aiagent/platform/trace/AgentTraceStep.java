package com.aiagent.platform.trace;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One row of an {@link AgentTrace}'s execution timeline, ordered by {@link #sequenceNumber} --
 * deliberately a FLAT list, not a {@code parentStepId} tree (a trimmed-down schema; see the
 * phase's own "do not blindly copy this schema, use the minimum required fields" permission).
 * Append-only once written (an existing step is never mutated after {@code TraceRecorder}
 * persists it), so this declares {@code createdAt} directly rather than extending {@code
 * BaseAuditableEntity} -- matching {@code BaseAuditableEntity}'s own documented guidance for
 * append-only entities.
 *
 * <p>{@link #inputSummary}/{@link #outputSummary}/{@link #errorMessage} are always already
 * redacted (see {@code TraceRedactor}) and length-capped by the time {@code TraceRecorder}
 * persists them -- never raw provider payloads, never full tool arguments/results, never a
 * secret. {@code traceId} is a plain UUID column (matching {@code ApprovalRequest}'s established
 * convention of plain UUID foreign-key columns rather than a JPA {@code @ManyToOne}); tenant
 * scoping for a step read always goes through its parent {@link AgentTrace} first.
 */
@Entity
@Table(name = "agent_trace_steps")
public class AgentTraceStep {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "trace_id", nullable = false)
    private UUID traceId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false, length = 30)
    private TraceStepType stepType;

    @Column(name = "name", length = 150)
    private String name;

    @Column(name = "success", nullable = false)
    private boolean success = true;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "input_summary", length = 1000)
    private String inputSummary;

    @Column(name = "output_summary", length = 1000)
    private String outputSummary;

    @Column(name = "input_tokens")
    private Integer inputTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    @Column(name = "model", length = 100)
    private String model;

    @Column(name = "provider", length = 30)
    private String provider;

    /** Phase N: the {@code ModelTier} {@code ModelRouter}/{@code StreamingModelRouter} selected for this LLM_CALL step -- {@code null} for every other step type and for every trace recorded before this phase. */
    @Column(name = "model_tier", length = 20)
    private String modelTier;

    /** Phase N: the router's reason code for this LLM_CALL step (e.g. {@code "LOW_COMPLEXITY"}, {@code "FIXED_MODE"}) -- never internal policy configuration or secret content. */
    @Column(name = "route_reason", length = 100)
    private String routeReason;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @NotNull
    @Column(name = "sequence_number", nullable = false)
    private Integer sequenceNumber;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getTraceId() {
        return traceId;
    }

    public void setTraceId(UUID traceId) {
        this.traceId = traceId;
    }

    public TraceStepType getStepType() {
        return stepType;
    }

    public void setStepType(TraceStepType stepType) {
        this.stepType = stepType;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getInputSummary() {
        return inputSummary;
    }

    public void setInputSummary(String inputSummary) {
        this.inputSummary = inputSummary;
    }

    public String getOutputSummary() {
        return outputSummary;
    }

    public void setOutputSummary(String outputSummary) {
        this.outputSummary = outputSummary;
    }

    public Integer getInputTokens() {
        return inputTokens;
    }

    public void setInputTokens(Integer inputTokens) {
        this.inputTokens = inputTokens;
    }

    public Integer getOutputTokens() {
        return outputTokens;
    }

    public void setOutputTokens(Integer outputTokens) {
        this.outputTokens = outputTokens;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getModelTier() {
        return modelTier;
    }

    public void setModelTier(String modelTier) {
        this.modelTier = modelTier;
    }

    public String getRouteReason() {
        return routeReason;
    }

    public void setRouteReason(String routeReason) {
        this.routeReason = routeReason;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public Integer getSequenceNumber() {
        return sequenceNumber;
    }

    public void setSequenceNumber(Integer sequenceNumber) {
        this.sequenceNumber = sequenceNumber;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
