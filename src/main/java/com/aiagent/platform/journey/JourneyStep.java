package com.aiagent.platform.journey;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.conversation.ConversationChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One step of a {@link CustomerJourney}'s live definition. {@link #id} is assigned by the
 * application (never {@code gen_random_uuid()} at the database level) precisely so a {@link
 * JourneyExecution}'s frozen {@code stepsSnapshot} can reference the exact same id forever, even
 * after this live row is edited or deleted -- see {@link CustomerJourney}'s Javadoc. {@link
 * #fallbackChannels} is stored as a pre-serialized JSON array of {@link ConversationChannel} names
 * (a plain {@code String} column, mirroring {@code AuditLog#getMetadata()}'s identical
 * JSON-as-text convention) -- an ORDERED list, evaluated first-eligible-wins (section 10).
 */
@Entity
@Table(name = "journey_steps", uniqueConstraints = @UniqueConstraint(name = "uq_journey_steps_journey_order", columnNames = {"journey_id", "step_order"}))
public class JourneyStep extends BaseAuditableEntity {

    @Id
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "journey_id", nullable = false)
    private UUID journeyId;

    @NotNull
    @Column(name = "step_order", nullable = false)
    private Integer stepOrder;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "step_type", nullable = false, length = 30)
    private JourneyStepType stepType;

    /** {@code SEND_MESSAGE}/{@code MAKE_CALL} only -- {@code null} means "use the execution's source channel" (section 9's default). */
    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_channel", length = 30)
    private ConversationChannel preferredChannel;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fallback_channels", columnDefinition = "jsonb")
    private String fallbackChannels;

    /** {@code WAIT} only -- how long to wait before the next step. */
    @Column(name = "wait_minutes")
    private Integer waitMinutes;

    /** {@code SEND_MESSAGE}/{@code MAKE_CALL} only -- a short, journey-author-written instruction describing the purpose of this outreach (e.g. "Follow up on their interest in a 2BHK apartment"); the LLM crafts the actual customer-facing wording via the existing {@code ChatService}/{@code AgentRuntime} pipeline (see {@code JourneyActionExecutor}), never a fixed template. */
    @Column(name = "purpose", length = 1000)
    private String purpose;

    /** {@code UPDATE_STAGE} only. */
    @Enumerated(EnumType.STRING)
    @Column(name = "target_stage", length = 30)
    private CustomerJourneyStage targetStage;

    /** {@code CONDITION} only -- {@code null} means this is a legacy passthrough step (Phase Q's original behavior), preserved for backward compatibility -- see {@link JourneyExecutionRunner}'s Javadoc. */
    @Enumerated(EnumType.STRING)
    @Column(name = "condition_field", length = 60)
    private ConditionField conditionField;

    @Enumerated(EnumType.STRING)
    @Column(name = "condition_operator", length = 30)
    private ConditionOperator conditionOperator;

    @Column(name = "condition_value", length = 500)
    private String conditionValue;

    /**
     * {@code CONDITION} only. Deliberately no foreign key to {@code journey_steps(id)} -- the live
     * step graph is fully deleted and reinserted on every journey edit (see {@link
     * CustomerJourneyService#update}), which would make a hard FK constraint fight that
     * replace-all pattern; branch-target validity is instead enforced at the application layer,
     * at save time, by {@code CustomerJourneyService} (section 8's explicit requirement) --
     * mirroring {@code JourneyActionAttempt#getStepId()}'s identical, already-established
     * reasoning for not using a DB-level FK here.
     */
    @Column(name = "on_true_step_id")
    private UUID onTrueStepId;

    @Column(name = "on_false_step_id")
    private UUID onFalseStepId;

    /** {@code SEND_MESSAGE} only -- defaults to {@link ChannelSelectionMode#FIXED} at the column level so every row written before this phase keeps behaving exactly as before. */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "channel_selection_mode", nullable = false, length = 20)
    private ChannelSelectionMode channelSelectionMode = ChannelSelectionMode.FIXED;

    /** {@code SEND_MESSAGE} only, optional -- a minor {@code SmartChannelSelector} scoring input, never used in {@code FIXED} mode. */
    @Enumerated(EnumType.STRING)
    @Column(name = "action_hint", length = 20)
    private ActionHint actionHint;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getJourneyId() {
        return journeyId;
    }

    public void setJourneyId(UUID journeyId) {
        this.journeyId = journeyId;
    }

    public Integer getStepOrder() {
        return stepOrder;
    }

    public void setStepOrder(Integer stepOrder) {
        this.stepOrder = stepOrder;
    }

    public JourneyStepType getStepType() {
        return stepType;
    }

    public void setStepType(JourneyStepType stepType) {
        this.stepType = stepType;
    }

    public ConversationChannel getPreferredChannel() {
        return preferredChannel;
    }

    public void setPreferredChannel(ConversationChannel preferredChannel) {
        this.preferredChannel = preferredChannel;
    }

    public String getFallbackChannels() {
        return fallbackChannels;
    }

    public void setFallbackChannels(String fallbackChannels) {
        this.fallbackChannels = fallbackChannels;
    }

    public Integer getWaitMinutes() {
        return waitMinutes;
    }

    public void setWaitMinutes(Integer waitMinutes) {
        this.waitMinutes = waitMinutes;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public CustomerJourneyStage getTargetStage() {
        return targetStage;
    }

    public void setTargetStage(CustomerJourneyStage targetStage) {
        this.targetStage = targetStage;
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

    public UUID getOnTrueStepId() {
        return onTrueStepId;
    }

    public void setOnTrueStepId(UUID onTrueStepId) {
        this.onTrueStepId = onTrueStepId;
    }

    public UUID getOnFalseStepId() {
        return onFalseStepId;
    }

    public void setOnFalseStepId(UUID onFalseStepId) {
        this.onFalseStepId = onFalseStepId;
    }

    public ChannelSelectionMode getChannelSelectionMode() {
        return channelSelectionMode;
    }

    public void setChannelSelectionMode(ChannelSelectionMode channelSelectionMode) {
        this.channelSelectionMode = channelSelectionMode;
    }

    public ActionHint getActionHint() {
        return actionHint;
    }

    public void setActionHint(ActionHint actionHint) {
        this.actionHint = actionHint;
    }
}
