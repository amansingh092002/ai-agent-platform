package com.aiagent.platform.voice;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * One phone number's opt-out from future outbound calls, scoped to one organization -- see the
 * phase's explicit "do not attempt to override the opt-out" requirement: once a row exists here,
 * {@code OutboundCallPolicyService} rejects every future outbound attempt (scheduled or
 * immediate) to that number for that organization, unconditionally.
 */
@Entity
@Table(name = "do_not_call_entries", uniqueConstraints = @UniqueConstraint(name = "uq_do_not_call_entries_org_phone", columnNames = {"organization_id", "phone_number"}))
public class DoNotCallEntry extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotBlank
    @Column(name = "phone_number", nullable = false, length = 30)
    private String phoneNumber;

    @Column(name = "reason", length = 500)
    private String reason;

    @NotNull
    @Column(name = "recorded_at", nullable = false)
    private LocalDateTime recordedAt;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDateTime getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(LocalDateTime recordedAt) {
        this.recordedAt = recordedAt;
    }
}
