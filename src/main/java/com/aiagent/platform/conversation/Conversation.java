package com.aiagent.platform.conversation;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * A chat conversation between an anonymous website visitor and one {@link
 * com.aiagent.platform.agent.Agent}. Belongs to exactly one organization and one agent; both
 * are plain scalar columns (no {@code @ManyToOne}), matching {@code Agent.organizationId} --
 * every caller already resolves the agent independently, and denormalizing organizationId here
 * lets {@code ChatService} defensively verify {@code conversation.organizationId ==
 * agent.organizationId} without an extra join.
 *
 * <p>{@link #visitorId} is a server-generated opaque token, never a SaaS user id -- website
 * visitors are anonymous and never get a platform account.
 */
@Entity
@Table(name = "conversations")
public class Conversation extends BaseAuditableEntity {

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

    @NotBlank
    @Size(max = 100)
    @Column(name = "visitor_id", nullable = false, length = 100)
    private String visitorId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ConversationStatus status;

    /**
     * Defaults to {@link ConversationChannel#WEB} both here and at the DB level (see the V22
     * migration) so every existing call site that never set this explicitly (e.g. {@code
     * ChatService#createConversation}) keeps producing WEB conversations unchanged.
     */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 30)
    private ConversationChannel channel = ConversationChannel.WEB;

    /** Phase Q1: the Customer 360 anchor this conversation belongs to -- nullable because every conversation created before this phase has none, and because an anonymous WEB visitor may never resolve to one at all. Resolved from the channel's own trusted identity (a WhatsApp phone, an Instagram IGSID) at conversation-creation time where possible -- never guessed from name/phone text in message content. */
    @Column(name = "customer_id")
    private UUID customerId;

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

    public String getVisitorId() {
        return visitorId;
    }

    public void setVisitorId(String visitorId) {
        this.visitorId = visitorId;
    }

    public ConversationStatus getStatus() {
        return status;
    }

    public void setStatus(ConversationStatus status) {
        this.status = status;
    }

    public ConversationChannel getChannel() {
        return channel;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
    }

    public void setChannel(ConversationChannel channel) {
        this.channel = channel;
    }
}
