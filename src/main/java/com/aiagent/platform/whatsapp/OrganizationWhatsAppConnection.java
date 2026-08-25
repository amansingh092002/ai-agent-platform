package com.aiagent.platform.whatsapp;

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
 * One organization's connection to Meta's WhatsApp Cloud API. At most one row per {@code
 * organizationId} -- reconnecting updates this row rather than creating a second, ambiguous one
 * (see {@code WhatsAppConnectionService#connect}), mirroring {@code
 * OrganizationCalendarConnection}/{@code OrganizationCrmConnection} exactly.
 *
 * <p>{@link #phoneNumberId} is GLOBALLY unique (a real DB constraint, see the V22 migration) --
 * it is Meta's own routing key for inbound webhook events, and {@code ChannelAgentRouter} trusts
 * this uniqueness to resolve exactly one tenant from it. A customer message can never carry or
 * influence which row this resolves to.
 *
 * <p>{@link #encryptedAccessToken} is opaque, AES-GCM-encrypted ciphertext (see {@code
 * WhatsAppCredentialStore}) -- this class never holds a plaintext token in a field. {@link
 * #toString()} is deliberately left as {@code Object}'s default so accidental logging of this
 * entity can never leak ciphertext.
 *
 * <p>{@link #defaultAgentId} must always be validated same-organization by the caller (see
 * {@code WhatsAppConnectionService#setDefaultAgent}) -- the FK itself only guarantees the agent
 * exists somewhere, not that it belongs to this organization.
 */
@Entity
@Table(name = "whatsapp_connections", uniqueConstraints = {
        @UniqueConstraint(name = "uq_whatsapp_connections_organization", columnNames = "organization_id"),
        @UniqueConstraint(name = "uq_whatsapp_connections_phone_number_id", columnNames = "phone_number_id")
})
public class OrganizationWhatsAppConnection extends BaseAuditableEntity {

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
    private WhatsAppProviderType provider;

    @Column(name = "business_account_id", length = 255)
    private String businessAccountId;

    @Column(name = "phone_number_id", length = 255)
    private String phoneNumberId;

    @Column(name = "display_phone_number", length = 50)
    private String displayPhoneNumber;

    @Column(name = "external_business_name", length = 255)
    private String externalBusinessName;

    @Column(name = "encrypted_access_token", columnDefinition = "text")
    private String encryptedAccessToken;

    @Column(name = "default_agent_id")
    private UUID defaultAgentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private WhatsAppConnectionStatus status;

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

    public WhatsAppProviderType getProvider() {
        return provider;
    }

    public void setProvider(WhatsAppProviderType provider) {
        this.provider = provider;
    }

    public String getBusinessAccountId() {
        return businessAccountId;
    }

    public void setBusinessAccountId(String businessAccountId) {
        this.businessAccountId = businessAccountId;
    }

    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    public void setPhoneNumberId(String phoneNumberId) {
        this.phoneNumberId = phoneNumberId;
    }

    public String getDisplayPhoneNumber() {
        return displayPhoneNumber;
    }

    public void setDisplayPhoneNumber(String displayPhoneNumber) {
        this.displayPhoneNumber = displayPhoneNumber;
    }

    public String getExternalBusinessName() {
        return externalBusinessName;
    }

    public void setExternalBusinessName(String externalBusinessName) {
        this.externalBusinessName = externalBusinessName;
    }

    public String getEncryptedAccessToken() {
        return encryptedAccessToken;
    }

    public void setEncryptedAccessToken(String encryptedAccessToken) {
        this.encryptedAccessToken = encryptedAccessToken;
    }

    public UUID getDefaultAgentId() {
        return defaultAgentId;
    }

    public void setDefaultAgentId(UUID defaultAgentId) {
        this.defaultAgentId = defaultAgentId;
    }

    public WhatsAppConnectionStatus getStatus() {
        return status;
    }

    public void setStatus(WhatsAppConnectionStatus status) {
        this.status = status;
    }

    public Long getVersion() {
        return version;
    }
}
