package com.aiagent.platform.journey;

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
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import jakarta.persistence.EntityListeners;

/**
 * One durable, append-only record of a single {@code CONDITION} step evaluation -- the
 * operator-facing detail the phase's own section 44 asks for (field/operator/result/nextStep),
 * and the durable half of the "trace" requirement from section 9 (the other half is a plain SLF4J
 * log line from {@link JourneyExecutionRunner} -- see that class's Javadoc for why a full second
 * trace hierarchy alongside {@code AgentTrace} was not built for a conversation-less step type).
 * No idempotency ceremony on insert: a duplicate row from a hypothetical retried worker has no
 * external side effect, unlike a duplicate message/call attempt.
 */
@Entity
@Table(name = "journey_condition_evaluations")
@EntityListeners(AuditingEntityListener.class)
public class JourneyConditionEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "execution_id", nullable = false)
    private UUID executionId;

    @NotNull
    @Column(name = "step_id", nullable = false)
    private UUID stepId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_field", nullable = false, length = 60)
    private ConditionField conditionField;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_operator", nullable = false, length = 30)
    private ConditionOperator conditionOperator;

    @Column(name = "condition_value", length = 500)
    private String conditionValue;

    @Column(name = "result", nullable = false)
    private boolean result;

    @Column(name = "next_step_id")
    private UUID nextStepId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getExecutionId() {
        return executionId;
    }

    public void setExecutionId(UUID executionId) {
        this.executionId = executionId;
    }

    public UUID getStepId() {
        return stepId;
    }

    public void setStepId(UUID stepId) {
        this.stepId = stepId;
    }

    public ConditionField getConditionField() {
        return conditionField;
    }

    public void setConditionField(ConditionField conditionField) {
        this.conditionField = conditionField;
    }

    public ConditionOperator getConditionOperator() {
        return conditionOperator;
    }

    public void setConditionOperator(ConditionOperator conditionOperator) {
        this.conditionOperator = conditionOperator;
    }

    public String getConditionValue() {
        return conditionValue;
    }

    public void setConditionValue(String conditionValue) {
        this.conditionValue = conditionValue;
    }

    public boolean isResult() {
        return result;
    }

    public void setResult(boolean result) {
        this.result = result;
    }

    public UUID getNextStepId() {
        return nextStepId;
    }

    public void setNextStepId(UUID nextStepId) {
        this.nextStepId = nextStepId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
