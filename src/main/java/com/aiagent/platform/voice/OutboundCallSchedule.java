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
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The minimal, database-backed outbound-call job queue -- see the phase's own explicit "prefer a
 * database-backed job pattern over relying solely on in-memory scheduled tasks" requirement. A
 * lightweight {@code @Scheduled} poller ({@code OutboundCallScheduler}) reads {@code SCHEDULED}
 * rows due now and hands them to {@code OutboundCallService} -- this row is the entire job
 * record, not a wrapper around a separate job platform (no Quartz).
 */
@Entity
@Table(name = "outbound_call_schedules")
public class OutboundCallSchedule extends BaseAuditableEntity {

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
    @Column(name = "phone_number", nullable = false, length = 30)
    private String phoneNumber;

    @Column(name = "customer_identity", length = 100)
    private String customerIdentity;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 30)
    private OutboundCallPurpose purpose;

    @NotNull
    @Column(name = "scheduled_at", nullable = false)
    private LocalDateTime scheduledAt;

    @NotNull
    @Column(name = "timezone", nullable = false, length = 50)
    private String timezone = "UTC";

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private OutboundCallScheduleStatus status;

    @Column(name = "related_lead_id")
    private UUID relatedLeadId;

    @Column(name = "related_appointment_id")
    private UUID relatedAppointmentId;

    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    @Column(name = "voice_session_id")
    private UUID voiceSessionId;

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

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getCustomerIdentity() {
        return customerIdentity;
    }

    public void setCustomerIdentity(String customerIdentity) {
        this.customerIdentity = customerIdentity;
    }

    public OutboundCallPurpose getPurpose() {
        return purpose;
    }

    public void setPurpose(OutboundCallPurpose purpose) {
        this.purpose = purpose;
    }

    public LocalDateTime getScheduledAt() {
        return scheduledAt;
    }

    public void setScheduledAt(LocalDateTime scheduledAt) {
        this.scheduledAt = scheduledAt;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public OutboundCallScheduleStatus getStatus() {
        return status;
    }

    public void setStatus(OutboundCallScheduleStatus status) {
        this.status = status;
    }

    public UUID getRelatedLeadId() {
        return relatedLeadId;
    }

    public void setRelatedLeadId(UUID relatedLeadId) {
        this.relatedLeadId = relatedLeadId;
    }

    public UUID getRelatedAppointmentId() {
        return relatedAppointmentId;
    }

    public void setRelatedAppointmentId(UUID relatedAppointmentId) {
        this.relatedAppointmentId = relatedAppointmentId;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public LocalDateTime getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(LocalDateTime lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }

    public UUID getVoiceSessionId() {
        return voiceSessionId;
    }

    public void setVoiceSessionId(UUID voiceSessionId) {
        this.voiceSessionId = voiceSessionId;
    }

    public Long getVersion() {
        return version;
    }
}
