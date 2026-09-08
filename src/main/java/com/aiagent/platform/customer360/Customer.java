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
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * The channel-agnostic Customer 360 anchor row -- "one real-world contact we can safely say is
 * the same person," aggregated from {@link CustomerChannelIdentity} rows and (optionally) a
 * {@code Lead}. Deliberately thin: this table never duplicates Lead/Conversation/Memory data, it
 * only provides a stable id those can point back to (see {@code Lead#getCustomerId()}). Created
 * lazily by {@link CustomerIdentityService} the first time a trusted channel identity needs one --
 * never speculatively, and never merged with another {@link Customer} after creation (see {@link
 * CustomerChannelIdentity}'s Javadoc for the one narrow, phone-based trusted-match rule that
 * decides which {@link Customer} a NEW identity attaches to).
 */
@Entity
@Table(name = "customers")
public class Customer extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "display_name", length = 200)
    private String displayName;

    @Column(name = "primary_lead_id")
    private UUID primaryLeadId;

    /** Phase Q1: an explicit customer preference, boosting {@code SmartChannelSelector}'s ranking among already-eligible channels only -- never overrides {@code ChannelEntitlementResolver}'s entitlement/consent decision (see that class's Javadoc). {@code null} means no stated preference. */
    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_channel", length = 30)
    private ConversationChannel preferredChannel;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public UUID getPrimaryLeadId() {
        return primaryLeadId;
    }

    public void setPrimaryLeadId(UUID primaryLeadId) {
        this.primaryLeadId = primaryLeadId;
    }

    public ConversationChannel getPreferredChannel() {
        return preferredChannel;
    }

    public void setPreferredChannel(ConversationChannel preferredChannel) {
        this.preferredChannel = preferredChannel;
    }
}
