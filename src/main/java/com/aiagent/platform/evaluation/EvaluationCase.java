package com.aiagent.platform.evaluation;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.router.ModelTier;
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
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One deterministic test case: a single user {@link #input} sent to the dataset's agent (via the
 * REAL {@code ChatService.sendMessage(..., dryRun=true)} path -- see {@code EvaluationRunner}),
 * plus a small set of optional pass/fail assertions -- see {@code EvaluationScorer} for exactly
 * how each is evaluated. Every assertion field is nullable/optional; a case with none set still
 * runs (and always at least checks the turn completed without error) but never fails on any
 * specific criterion it does not declare.
 *
 * <p>{@code expectedAnswerHints}/{@code forbiddenAnswerHints} are newline-separated plain
 * substrings (deliberately NOT an LLM judge -- see the phase spec's own "do not rely only on an
 * LLM judge" requirement) checked case-insensitively against the assistant's final response text.
 */
@Entity
@Table(name = "evaluation_cases")
public class EvaluationCase extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "dataset_id", nullable = false)
    private UUID datasetId;

    @NotBlank
    @Column(name = "input", nullable = false, length = 4000)
    private String input;

    /** The model must have called this tool (by name) during the turn for this case to pass. Null means "no requirement." */
    @Column(name = "expected_tool", length = 150)
    private String expectedTool;

    /** The model must NOT have called this tool during the turn. Null means "no requirement." */
    @Column(name = "forbid_tool", length = 150)
    private String forbidTool;

    @Column(name = "expected_answer_hints", columnDefinition = "text")
    private String expectedAnswerHints;

    @Column(name = "forbidden_answer_hints", columnDefinition = "text")
    private String forbiddenAnswerHints;

    @Column(name = "max_latency_ms")
    private Long maxLatencyMs;

    @Column(name = "max_total_tokens")
    private Integer maxTotalTokens;

    @Column(name = "max_estimated_cost_usd", precision = 12, scale = 6)
    private BigDecimal maxEstimatedCostUsd;

    /** If true, this case passes only if the turn actually paused for human approval (see {@code AgentRuntimeResult#isPendingApproval()}). */
    @Column(name = "require_approval", nullable = false)
    private boolean requireApproval = false;

    /** Phase N: which {@link ModelTier} an AUTO-mode agent's router was expected to select for this case's turn -- see {@code EvaluationScorer}, which checks it against the linked trace's recorded LLM_CALL step(s). {@code null} means "no assertion" (the default, and the only meaningful value for a FIXED-mode agent, where tier is purely observational). */
    @Enumerated(EnumType.STRING)
    @Column(name = "expected_model_tier", length = 20)
    private ModelTier expectedModelTier;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getDatasetId() {
        return datasetId;
    }

    public void setDatasetId(UUID datasetId) {
        this.datasetId = datasetId;
    }

    public String getInput() {
        return input;
    }

    public void setInput(String input) {
        this.input = input;
    }

    public String getExpectedTool() {
        return expectedTool;
    }

    public void setExpectedTool(String expectedTool) {
        this.expectedTool = expectedTool;
    }

    public String getForbidTool() {
        return forbidTool;
    }

    public void setForbidTool(String forbidTool) {
        this.forbidTool = forbidTool;
    }

    public String getExpectedAnswerHints() {
        return expectedAnswerHints;
    }

    public void setExpectedAnswerHints(String expectedAnswerHints) {
        this.expectedAnswerHints = expectedAnswerHints;
    }

    public String getForbiddenAnswerHints() {
        return forbiddenAnswerHints;
    }

    public void setForbiddenAnswerHints(String forbiddenAnswerHints) {
        this.forbiddenAnswerHints = forbiddenAnswerHints;
    }

    public Long getMaxLatencyMs() {
        return maxLatencyMs;
    }

    public void setMaxLatencyMs(Long maxLatencyMs) {
        this.maxLatencyMs = maxLatencyMs;
    }

    public Integer getMaxTotalTokens() {
        return maxTotalTokens;
    }

    public void setMaxTotalTokens(Integer maxTotalTokens) {
        this.maxTotalTokens = maxTotalTokens;
    }

    public BigDecimal getMaxEstimatedCostUsd() {
        return maxEstimatedCostUsd;
    }

    public void setMaxEstimatedCostUsd(BigDecimal maxEstimatedCostUsd) {
        this.maxEstimatedCostUsd = maxEstimatedCostUsd;
    }

    public boolean isRequireApproval() {
        return requireApproval;
    }

    public void setRequireApproval(boolean requireApproval) {
        this.requireApproval = requireApproval;
    }

    public ModelTier getExpectedModelTier() {
        return expectedModelTier;
    }

    public void setExpectedModelTier(ModelTier expectedModelTier) {
        this.expectedModelTier = expectedModelTier;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
