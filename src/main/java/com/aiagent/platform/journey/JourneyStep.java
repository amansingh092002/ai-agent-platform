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
}
