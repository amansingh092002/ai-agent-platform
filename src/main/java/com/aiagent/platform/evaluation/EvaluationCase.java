package com.aiagent.platform.evaluation;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.ChannelAvailabilityAction;
import com.aiagent.platform.journey.CustomerJourneyStage;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyTriggerType;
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

    /**
     * Phase Q1.1: {@code CHAT} (the default, so every case created before this phase is unchanged)
     * routes through {@code EvaluationRunner}'s original {@code ChatService} path; {@code JOURNEY}
     * routes through its new journey-case path -- see that class's Javadoc. Every field below this
     * one is {@code JOURNEY}-only and ignored for a {@code CHAT} case.
     */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "case_type", nullable = false, length = 20)
    private EvaluationCaseType caseType = EvaluationCaseType.CHAT;

    /** {@code JOURNEY} only -- which {@code CustomerJourney} this case triggers. A journey id that does not resolve within this dataset's own organization is not an error at save time (mirrors {@code EvaluationCase}'s existing "no cross-referential validation beyond the dataset's own agent" convention) -- it simply means {@link #expectedJourneyStarted} can only ever observe {@code false}, exactly like pointing a case at a since-deleted journey would. */
    @Column(name = "journey_id")
    private UUID journeyId;

    /** {@code JOURNEY} only -- the trusted business event {@code JourneyTriggerService#onTrustedEvent} fires, exactly as {@code LeadService}/{@code AppointmentService} already do in production; never anything derived from LLM output. */
    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", length = 30)
    private JourneyTriggerType triggerType;

    /** {@code JOURNEY} only, optional -- reuse this already-isolated, evaluation-owned {@code Customer} (with whatever channel identities/response-history/opt-out state the operator already set up on it) instead of the runner creating a fresh default one. See {@code EvaluationRunner}'s journey-case Javadoc. */
    @Column(name = "test_customer_id")
    private UUID testCustomerId;

    /** {@code JOURNEY} only -- after triggering, also simulate the customer replying via the REAL {@code JourneyResponseListener} path (section 9's "use the real application service path, never fake an inbound event by directly changing database status" requirement). */
    @Column(name = "simulate_customer_reply", nullable = false)
    private boolean simulateCustomerReply = false;

    /** {@code JOURNEY} only -- caps how many {@code JourneyExecutionRunner#process} steps the evaluation harness will drive this one case's execution through before giving up, independent of (and in addition to) that runner's own production max-transitions ceiling. */
    @Column(name = "max_journey_steps", nullable = false)
    private int maxJourneySteps = 20;

    /** {@code JOURNEY} only -- {@code null} means "no assertion." {@code true} requires a {@code JourneyExecution} to have actually been created; {@code false} requires that none was (e.g. a case deliberately pointing at an invalid/nonexistent journey). */
    @Column(name = "expected_journey_started")
    private Boolean expectedJourneyStarted;

    @Enumerated(EnumType.STRING)
    @Column(name = "expected_journey_status", length = 20)
    private JourneyExecutionStatus expectedJourneyStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "expected_stage", length = 30)
    private CustomerJourneyStage expectedStage;

    /** The {@code stepOrder} the execution is expected to have reached (or completed at) once the harness stops driving it forward. */
    @Column(name = "expected_step_order")
    private Integer expectedStepOrder;

    /** The channel the harness expects a {@code SEND_MESSAGE}/{@code MAKE_CALL} step to have actually selected -- checked against the real {@code JourneyActionAttempt} row, never a second computation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "expected_selected_channel", length = 30)
    private ConversationChannel expectedSelectedChannel;

    /** For a {@code CONDITION} step -- checked against the real {@code JourneyConditionEvaluation} row's {@code result}. */
    @Column(name = "expected_condition_result")
    private Boolean expectedConditionResult;

    /** The entitlement decision the harness expects a skipped outbound attempt to have recorded (e.g. {@code NOT_SUBSCRIBED}) -- checked against the real {@code JourneyActionAttempt#getDecision()}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "expected_skipped_reason", length = 30)
    private ChannelAvailabilityAction expectedSkippedReason;

    /** For a {@code CONDITION} step -- the {@code stepOrder} the harness expects the branch to have jumped to. */
    @Column(name = "expected_next_step_order")
    private Integer expectedNextStepOrder;

    /** The execution's expected {@code endedReason} once it reaches a terminal status (e.g. {@code "JOURNEY_COMPLETED"}, {@code "CUSTOMER_RESPONDED"}) -- a free-text short code, matching {@code JourneyExecution#getEndedReason()}'s own type exactly rather than inventing a closed enum for a field production itself does not constrain. */
    @Column(name = "expected_journey_outcome", length = 60)
    private String expectedJourneyOutcome;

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

    public EvaluationCaseType getCaseType() {
        return caseType;
    }

    public void setCaseType(EvaluationCaseType caseType) {
        this.caseType = caseType;
    }

    public UUID getJourneyId() {
        return journeyId;
    }

    public void setJourneyId(UUID journeyId) {
        this.journeyId = journeyId;
    }

    public JourneyTriggerType getTriggerType() {
        return triggerType;
    }

    public void setTriggerType(JourneyTriggerType triggerType) {
        this.triggerType = triggerType;
    }

    public UUID getTestCustomerId() {
        return testCustomerId;
    }

    public void setTestCustomerId(UUID testCustomerId) {
        this.testCustomerId = testCustomerId;
    }

    public boolean isSimulateCustomerReply() {
        return simulateCustomerReply;
    }

    public void setSimulateCustomerReply(boolean simulateCustomerReply) {
        this.simulateCustomerReply = simulateCustomerReply;
    }

    public int getMaxJourneySteps() {
        return maxJourneySteps;
    }

    public void setMaxJourneySteps(int maxJourneySteps) {
        this.maxJourneySteps = maxJourneySteps;
    }

    public Boolean getExpectedJourneyStarted() {
        return expectedJourneyStarted;
    }

    public void setExpectedJourneyStarted(Boolean expectedJourneyStarted) {
        this.expectedJourneyStarted = expectedJourneyStarted;
    }

    public JourneyExecutionStatus getExpectedJourneyStatus() {
        return expectedJourneyStatus;
    }

    public void setExpectedJourneyStatus(JourneyExecutionStatus expectedJourneyStatus) {
        this.expectedJourneyStatus = expectedJourneyStatus;
    }

    public CustomerJourneyStage getExpectedStage() {
        return expectedStage;
    }

    public void setExpectedStage(CustomerJourneyStage expectedStage) {
        this.expectedStage = expectedStage;
    }

    public Integer getExpectedStepOrder() {
        return expectedStepOrder;
    }

    public void setExpectedStepOrder(Integer expectedStepOrder) {
        this.expectedStepOrder = expectedStepOrder;
    }

    public ConversationChannel getExpectedSelectedChannel() {
        return expectedSelectedChannel;
    }

    public void setExpectedSelectedChannel(ConversationChannel expectedSelectedChannel) {
        this.expectedSelectedChannel = expectedSelectedChannel;
    }

    public Boolean getExpectedConditionResult() {
        return expectedConditionResult;
    }

    public void setExpectedConditionResult(Boolean expectedConditionResult) {
        this.expectedConditionResult = expectedConditionResult;
    }

    public ChannelAvailabilityAction getExpectedSkippedReason() {
        return expectedSkippedReason;
    }

    public void setExpectedSkippedReason(ChannelAvailabilityAction expectedSkippedReason) {
        this.expectedSkippedReason = expectedSkippedReason;
    }

    public Integer getExpectedNextStepOrder() {
        return expectedNextStepOrder;
    }

    public void setExpectedNextStepOrder(Integer expectedNextStepOrder) {
        this.expectedNextStepOrder = expectedNextStepOrder;
    }

    public String getExpectedJourneyOutcome() {
        return expectedJourneyOutcome;
    }

    public void setExpectedJourneyOutcome(String expectedJourneyOutcome) {
        this.expectedJourneyOutcome = expectedJourneyOutcome;
    }
}
