package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import jakarta.persistence.EntityListeners;

/**
 * One concrete outbound-action attempt -- append-only (like {@code AuditLog}, hence no {@code
 * updated_at}), and the idempotency key from section 30: {@code (executionId, stepId,
 * attemptNumber)} is a real, database-enforced unique constraint, so two scheduler workers racing
 * on the same claimed execution can never both record (and therefore never both actually dispatch)
 * the same concrete attempt -- see {@link JourneyExecutionRunner}'s Javadoc for how the insert-
 * before-dispatch ordering makes this authoritative rather than advisory.
 *
 * <p>Also doubles as the audit trail section 39 asks for: which channel was selected, why, whether
 * a fallback was tried, and the outcome -- readable directly for the Journey Execution page
 * (section 46) without needing to join through {@code AgentTrace}.
 */
@Entity
@Table(
        name = "journey_action_attempts",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_journey_action_attempts_execution_step_attempt", columnNames = {"execution_id", "step_id", "attempt_number"}))
@EntityListeners(AuditingEntityListener.class)
public class JourneyActionAttempt {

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

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "requested_channel", nullable = false, length = 30)
    private ConversationChannel requestedChannel;

    @Enumerated(EnumType.STRING)
    @Column(name = "selected_channel", length = 30)
    private ConversationChannel selectedChannel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 30)
    private ChannelAvailabilityAction decision;

    @Column(name = "reason_code", length = 60)
    private String reasonCode;

    @Column(name = "fallback_attempted", nullable = false)
    private boolean fallbackAttempted;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private JourneyActionOutcome outcome;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Phase Q1: the human-readable explanation behind a {@code SmartChannelSelector} pick (e.g. "Instagram scored highest: source channel + 2 prior replies") -- deliberately separate from {@link #reasonCode}, which is a short entitlement decision code, so neither meaning is overloaded. {@code null} for {@link ChannelSelectionMode#FIXED} steps. */
    @Column(name = "selection_reason", length = 500)
    private String selectionReason;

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

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public void setAttemptNumber(int attemptNumber) {
        this.attemptNumber = attemptNumber;
    }

    public ConversationChannel getRequestedChannel() {
        return requestedChannel;
    }

    public void setRequestedChannel(ConversationChannel requestedChannel) {
        this.requestedChannel = requestedChannel;
    }

    public ConversationChannel getSelectedChannel() {
        return selectedChannel;
    }

    public void setSelectedChannel(ConversationChannel selectedChannel) {
        this.selectedChannel = selectedChannel;
    }

    public ChannelAvailabilityAction getDecision() {
        return decision;
    }

    public void setDecision(ChannelAvailabilityAction decision) {
        this.decision = decision;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public void setReasonCode(String reasonCode) {
        this.reasonCode = reasonCode;
    }

    public boolean isFallbackAttempted() {
        return fallbackAttempted;
    }

    public void setFallbackAttempted(boolean fallbackAttempted) {
        this.fallbackAttempted = fallbackAttempted;
    }

    public JourneyActionOutcome getOutcome() {
        return outcome;
    }

    public void setOutcome(JourneyActionOutcome outcome) {
        this.outcome = outcome;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getSelectionReason() {
        return selectionReason;
    }

    public void setSelectionReason(String selectionReason) {
        this.selectionReason = selectionReason;
    }
}
