package com.aiagent.platform.evaluation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** The outcome of running one {@link EvaluationCase} within one {@link EvaluationRun} -- append-only, never mutated after creation. {@link #traceId} is the {@code AgentTrace} this case's execution produced (nullable only if the trace write itself failed -- see {@code TraceRecorder}'s never-throw contract), letting the frontend jump straight from a failed result to its full execution timeline. */
@Entity
@Table(name = "evaluation_results")
public class EvaluationResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @NotNull
    @Column(name = "case_id", nullable = false)
    private UUID caseId;

    @Column(name = "trace_id")
    private UUID traceId;

    /** Phase Q1.1: the {@code JourneyExecution} this case's journey-case run produced, if any -- lets the frontend jump straight to the existing Journey Execution detail page, exactly like {@link #traceId} already does for the Trace detail page. {@code null} for a {@code CHAT} case, or a {@code JOURNEY} case whose execution was never created (see {@code EvaluationCase#getExpectedJourneyStarted()}). */
    @Column(name = "journey_execution_id")
    private UUID journeyExecutionId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EvaluationResultStatus status;

    @Column(name = "score", precision = 5, scale = 2)
    private BigDecimal score;

    @Column(name = "evaluator_result_json", columnDefinition = "text")
    private String evaluatorResultJson;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "total_tokens")
    private Integer totalTokens;

    @Column(name = "estimated_cost_usd", precision = 12, scale = 6)
    private BigDecimal estimatedCostUsd;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public void setRunId(UUID runId) {
        this.runId = runId;
    }

    public UUID getCaseId() {
        return caseId;
    }

    public void setCaseId(UUID caseId) {
        this.caseId = caseId;
    }

    public UUID getTraceId() {
        return traceId;
    }

    public void setTraceId(UUID traceId) {
        this.traceId = traceId;
    }

    public UUID getJourneyExecutionId() {
        return journeyExecutionId;
    }

    public void setJourneyExecutionId(UUID journeyExecutionId) {
        this.journeyExecutionId = journeyExecutionId;
    }

    public EvaluationResultStatus getStatus() {
        return status;
    }

    public void setStatus(EvaluationResultStatus status) {
        this.status = status;
    }

    public BigDecimal getScore() {
        return score;
    }

    public void setScore(BigDecimal score) {
        this.score = score;
    }

    public String getEvaluatorResultJson() {
        return evaluatorResultJson;
    }

    public void setEvaluatorResultJson(String evaluatorResultJson) {
        this.evaluatorResultJson = evaluatorResultJson;
    }

    public Long getLatencyMs() {
        return latencyMs;
    }

    public void setLatencyMs(Long latencyMs) {
        this.latencyMs = latencyMs;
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

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
