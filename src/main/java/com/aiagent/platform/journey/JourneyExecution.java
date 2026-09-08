package com.aiagent.platform.journey;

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
import java.time.LocalDateTime;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One customer's run through one {@link CustomerJourney}. {@link #stepsSnapshot} is a JSON array
 * of {@link JourneyStepSnapshot} captured verbatim from the journey's live steps at the moment
 * this execution was created -- {@link JourneyExecutionRunner} reads ONLY from here, never from
 * the live {@code journey_steps} table, so a later edit to the journey can never retroactively
 * change this execution's behavior (section 59). {@link #journeyVersion} is recorded purely for
 * display/audit (which edit produced this snapshot).
 *
 * <p>{@link #sourceChannel} (where this customer/lead originated) and {@link #primaryChannel}
 * (the channel this execution currently prefers for outreach) are deliberately separate fields --
 * see the phase's own explicit "source and follow-up channel must be separate concepts"
 * requirement. {@link #status}/{@link #nextRunAt} are what {@link JourneyExecutionRepository
 * #claimDue} atomically claims (see that method's Javadoc for the multi-instance-safe mechanism).
 * {@link #transitionCount} is a hard ceiling against self-triggering loops (section 32); {@link
 * #expiresAt} is a hard ceiling against a journey running forever (section 33) -- both checked by
 * {@link JourneyExecutionRunner} before taking any action, never only at creation time.
 */
@Entity
@Table(name = "journey_executions")
public class JourneyExecution extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "journey_id", nullable = false)
    private UUID journeyId;

    @NotNull
    @Column(name = "journey_version", nullable = false)
    private Long journeyVersion;

    @NotNull
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "steps_snapshot", nullable = false, columnDefinition = "jsonb")
    private String stepsSnapshot;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(name = "lead_id")
    private UUID leadId;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "source_channel", nullable = false, length = 30)
    private ConversationChannel sourceChannel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "primary_channel", nullable = false, length = 30)
    private ConversationChannel primaryChannel;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "stage", nullable = false, length = 30)
    private CustomerJourneyStage stage = CustomerJourneyStage.NEW;

    @Column(name = "current_step_order", nullable = false)
    private int currentStepOrder;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private JourneyExecutionStatus status;

    @Column(name = "next_run_at")
    private LocalDateTime nextRunAt;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "transition_count", nullable = false)
    private int transitionCount;

    @NotNull
    @Column(name = "timezone", nullable = false, length = 50)
    private String timezone = "UTC";

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @NotNull
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "last_customer_reply_at")
    private LocalDateTime lastCustomerReplyAt;

    @Column(name = "ended_reason", length = 60)
    private String endedReason;

    /** Phase Q1: when {@link JourneyExecutionRepository#claimDue} actually claimed this row -- lets {@code JourneyScheduler}'s recovery pass detect a stuck {@code PROCESSING} row (a crashed worker) by age, never by blindly retrying it (see that scheduler's Javadoc). */
    @Column(name = "processing_started_at")
    private LocalDateTime processingStartedAt;

    /**
     * Phase Q1.1 (found via manual E2E -- see {@code V34}'s migration comment): {@code true} only
     * for an execution {@code JourneyEvaluationExecutor} created, set atomically at creation time
     * (never a separate follow-up write, which would leave a race window). The REAL, unmodified
     * {@code JourneyScheduler} structurally can never claim a row where this is {@code true} (see
     * {@link JourneyExecutionRepository#claimDue}'s {@code WHERE} clause) -- only {@link
     * JourneyExecutionRepository#claimEvaluationDue} can, and only {@code
     * JourneyEvaluationExecutor} calls that method. This is what makes it safe for an evaluation
     * execution to be a REAL row in this table rather than some separate, parallel structure.
     */
    @Column(name = "is_evaluation", nullable = false)
    private boolean isEvaluation;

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

    public UUID getJourneyId() {
        return journeyId;
    }

    public void setJourneyId(UUID journeyId) {
        this.journeyId = journeyId;
    }

    public Long getJourneyVersion() {
        return journeyVersion;
    }

    public void setJourneyVersion(Long journeyVersion) {
        this.journeyVersion = journeyVersion;
    }

    public String getStepsSnapshot() {
        return stepsSnapshot;
    }

    public void setStepsSnapshot(String stepsSnapshot) {
        this.stepsSnapshot = stepsSnapshot;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
    }

    public UUID getLeadId() {
        return leadId;
    }

    public void setLeadId(UUID leadId) {
        this.leadId = leadId;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public ConversationChannel getSourceChannel() {
        return sourceChannel;
    }

    public void setSourceChannel(ConversationChannel sourceChannel) {
        this.sourceChannel = sourceChannel;
    }

    public ConversationChannel getPrimaryChannel() {
        return primaryChannel;
    }

    public void setPrimaryChannel(ConversationChannel primaryChannel) {
        this.primaryChannel = primaryChannel;
    }

    public CustomerJourneyStage getStage() {
        return stage;
    }

    public void setStage(CustomerJourneyStage stage) {
        this.stage = stage;
    }

    public int getCurrentStepOrder() {
        return currentStepOrder;
    }

    public void setCurrentStepOrder(int currentStepOrder) {
        this.currentStepOrder = currentStepOrder;
    }

    public JourneyExecutionStatus getStatus() {
        return status;
    }

    public void setStatus(JourneyExecutionStatus status) {
        this.status = status;
    }

    public LocalDateTime getNextRunAt() {
        return nextRunAt;
    }

    public void setNextRunAt(LocalDateTime nextRunAt) {
        this.nextRunAt = nextRunAt;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(int attemptCount) {
        this.attemptCount = attemptCount;
    }

    public int getTransitionCount() {
        return transitionCount;
    }

    public void setTransitionCount(int transitionCount) {
        this.transitionCount = transitionCount;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getLastCustomerReplyAt() {
        return lastCustomerReplyAt;
    }

    public void setLastCustomerReplyAt(LocalDateTime lastCustomerReplyAt) {
        this.lastCustomerReplyAt = lastCustomerReplyAt;
    }

    public String getEndedReason() {
        return endedReason;
    }

    public void setEndedReason(String endedReason) {
        this.endedReason = endedReason;
    }

    public Long getVersion() {
        return version;
    }

    public LocalDateTime getProcessingStartedAt() {
        return processingStartedAt;
    }

    public void setProcessingStartedAt(LocalDateTime processingStartedAt) {
        this.processingStartedAt = processingStartedAt;
    }

    public boolean isEvaluation() {
        return isEvaluation;
    }

    public void setEvaluation(boolean evaluation) {
        this.isEvaluation = evaluation;
    }
}
