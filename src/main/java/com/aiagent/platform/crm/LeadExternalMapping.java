package com.aiagent.platform.crm;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import com.aiagent.platform.lead.Lead;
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
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The durable link between one local {@link Lead} and its external CRM object -- the mechanism
 * behind the phase's own explicit "maintain local mapping... if the same local lead is
 * synchronized again, update existing CRM record instead of creating a duplicate" requirement.
 * Plain scalar {@code leadId} (no {@code @ManyToOne}), matching {@code Lead}'s own established
 * convention of plain scalar ids.
 *
 * <p>{@link #externalId} is {@code null} while {@link #status} is {@link CrmSyncStatus#FAILED}
 * (a sync attempt found/created nothing) -- {@link #lastError} then carries a safe, user-facing
 * reason. The row itself is never deleted on failure (see {@code CrmSyncService}): keeping it
 * lets a later retry update the SAME row rather than losing the sync history.
 */
@Entity
@Table(name = "lead_external_mappings", uniqueConstraints = @UniqueConstraint(columnNames = {"lead_id", "provider"}))
public class LeadExternalMapping extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "lead_id", nullable = false)
    private UUID leadId;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private CrmProviderType provider;

    @Column(name = "external_id", length = 255)
    private String externalId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CrmSyncStatus status;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "last_synced_at")
    private LocalDateTime lastSyncedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getLeadId() {
        return leadId;
    }

    public void setLeadId(UUID leadId) {
        this.leadId = leadId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public CrmProviderType getProvider() {
        return provider;
    }

    public void setProvider(CrmProviderType provider) {
        this.provider = provider;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public CrmSyncStatus getStatus() {
        return status;
    }

    public void setStatus(CrmSyncStatus status) {
        this.status = status;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public LocalDateTime getLastSyncedAt() {
        return lastSyncedAt;
    }

    public void setLastSyncedAt(LocalDateTime lastSyncedAt) {
        this.lastSyncedAt = lastSyncedAt;
    }

    public Long getVersion() {
        return version;
    }
}
