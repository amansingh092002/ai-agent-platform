package com.aiagent.platform.voice;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One organization's assigned business phone number. At most one row per {@code organizationId}
 * -- mirrors {@code OrganizationWhatsAppConnection} exactly. Unlike WhatsApp, there is no per-
 * organization telephony credential to store: the platform operates ONE Twilio account
 * (configured via {@code TWILIO_ACCOUNT_SID}/{@code TWILIO_AUTH_TOKEN}), and an organization is
 * simply assigned one of its numbers -- so this entity never holds an encrypted secret.
 *
 * <p>{@link #phoneNumber} is GLOBALLY unique (a real DB constraint, see the V23 migration) -- it
 * is the actual routing key {@code VoiceChannelRouter} trusts to resolve an inbound call to
 * exactly one tenant. {@link #defaultAgentId} must always be validated same-organization by the
 * caller (see {@code VoiceConnectionService#setDefaultAgent}).
 */
@Entity
@Table(name = "voice_connections", uniqueConstraints = {
        @UniqueConstraint(name = "uq_voice_connections_organization", columnNames = "organization_id"),
        @UniqueConstraint(name = "uq_voice_connections_phone_number", columnNames = "phone_number")
})
public class OrganizationVoiceConnection extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private VoiceProviderType provider;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Column(name = "default_agent_id")
    private UUID defaultAgentId;

    /** Where a live call is transferred on explicit human handoff -- see {@code TransferToHumanTool}. Optional: a connection with no configured transfer number ends the call safely with a fallback message instead of attempting a transfer. */
    @Column(name = "transfer_phone_number", length = 30)
    private String transferPhoneNumber;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private VoiceConnectionStatus status;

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

    public VoiceProviderType getProvider() {
        return provider;
    }

    public void setProvider(VoiceProviderType provider) {
        this.provider = provider;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public UUID getDefaultAgentId() {
        return defaultAgentId;
    }

    public void setDefaultAgentId(UUID defaultAgentId) {
        this.defaultAgentId = defaultAgentId;
    }

    public String getTransferPhoneNumber() {
        return transferPhoneNumber;
    }

    public void setTransferPhoneNumber(String transferPhoneNumber) {
        this.transferPhoneNumber = transferPhoneNumber;
    }

    public VoiceConnectionStatus getStatus() {
        return status;
    }

    public void setStatus(VoiceConnectionStatus status) {
        this.status = status;
    }

    public Long getVersion() {
        return version;
    }
}
