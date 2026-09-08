package com.aiagent.platform.customer360;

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
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One channel-native identity (a WhatsApp phone, an Instagram IGSID, a voice caller number, a web
 * visitor token) observed for a {@link Customer}, scoped to one organization -- see the phase's
 * own "Customer Channel Identity Registry" requirement.
 *
 * <p><strong>Identity linking (do not weaken):</strong> a new identity is attached to an EXISTING
 * {@link Customer} only when {@link com.aiagent.platform.customer360.CustomerIdentityService}
 * finds an existing, {@link #verified} identity in the SAME organization with the exact same
 * normalized phone number on a phone-native channel ({@code WHATSAPP}/{@code VOICE}) -- see that
 * class's Javadoc. Two identities are NEVER linked because they share a name, a company, an
 * email-looking string extracted from message content, or any LLM guess -- see the phase's own
 * explicit "do not blindly merge identities" requirement. Instagram/Web identities are never
 * {@link #verified} in V1 (an IGSID is not a phone number; a web visitor token is an unauthenticated
 * browser-local value), so they never trigger or receive an automatic link -- each gets its own
 * {@link Customer} unless a future, explicit, human-confirmed linking action is added.
 *
 * <p>{@link #reachable} is a deliberately simple boolean (not a scoring/inference field) -- {@code
 * false} only for a channel this application has independently confirmed is unusable (e.g. a
 * provider bounce), never inferred from silence. {@link #optedOut} is the channel-agnostic
 * opt-out flag {@link com.aiagent.platform.journey.ChannelEntitlementResolver} checks for every
 * channel; for {@code VOICE} specifically, the resolver ALSO consults the existing, pre-existing
 * {@code DoNotCallEntryRepository} (see that class's Javadoc) -- this column does not replace it,
 * it extends the same protection to every other channel.
 */
@Entity
@Table(
        name = "customer_channel_identities",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_customer_channel_identities_org_channel_identity",
                columnNames = {"organization_id", "channel", "external_identity"}))
public class CustomerChannelIdentity extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 30)
    private ConversationChannel channel;

    @NotBlank
    @Column(name = "external_identity", nullable = false, length = 255)
    private String externalIdentity;

    @Column(name = "verified", nullable = false)
    private boolean verified;

    @Column(name = "reachable", nullable = false)
    private boolean reachable = true;

    @Column(name = "opted_out", nullable = false)
    private boolean optedOut;

    @Column(name = "last_verified_at")
    private LocalDateTime lastVerifiedAt;

    /**
     * Phase Q1: simple, incrementally-updated per-channel response-history counters -- {@code
     * SmartChannelSelector}'s "response rate" scoring input, deliberately a pair of counters
     * rather than a heavy interaction-log table (sufficient for the phase's own "messages sent /
     * replies / response rate" example). {@link #messagesSent} == 0 is treated as UNKNOWN/no-
     * penalty by the selector, never coerced into a 0% rate.
     */
    @Column(name = "messages_sent", nullable = false)
    private int messagesSent;

    @Column(name = "replies_received", nullable = false)
    private int repliesReceived;

    @Column(name = "last_message_sent_at")
    private LocalDateTime lastMessageSentAt;

    @Column(name = "last_reply_at")
    private LocalDateTime lastReplyAt;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public void setCustomerId(UUID customerId) {
        this.customerId = customerId;
    }

    public ConversationChannel getChannel() {
        return channel;
    }

    public void setChannel(ConversationChannel channel) {
        this.channel = channel;
    }

    public String getExternalIdentity() {
        return externalIdentity;
    }

    public void setExternalIdentity(String externalIdentity) {
        this.externalIdentity = externalIdentity;
    }

    public boolean isVerified() {
        return verified;
    }

    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    public boolean isReachable() {
        return reachable;
    }

    public void setReachable(boolean reachable) {
        this.reachable = reachable;
    }

    public boolean isOptedOut() {
        return optedOut;
    }

    public void setOptedOut(boolean optedOut) {
        this.optedOut = optedOut;
    }

    public LocalDateTime getLastVerifiedAt() {
        return lastVerifiedAt;
    }

    public void setLastVerifiedAt(LocalDateTime lastVerifiedAt) {
        this.lastVerifiedAt = lastVerifiedAt;
    }

    public int getMessagesSent() {
        return messagesSent;
    }

    public void setMessagesSent(int messagesSent) {
        this.messagesSent = messagesSent;
    }

    public int getRepliesReceived() {
        return repliesReceived;
    }

    public void setRepliesReceived(int repliesReceived) {
        this.repliesReceived = repliesReceived;
    }

    public LocalDateTime getLastMessageSentAt() {
        return lastMessageSentAt;
    }

    public void setLastMessageSentAt(LocalDateTime lastMessageSentAt) {
        this.lastMessageSentAt = lastMessageSentAt;
    }

    public LocalDateTime getLastReplyAt() {
        return lastReplyAt;
    }

    public void setLastReplyAt(LocalDateTime lastReplyAt) {
        this.lastReplyAt = lastReplyAt;
    }
}
