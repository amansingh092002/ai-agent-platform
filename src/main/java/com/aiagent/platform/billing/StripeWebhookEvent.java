package com.aiagent.platform.billing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * The idempotency ledger for inbound Stripe webhook deliveries -- see {@code
 * StripeWebhookService}. {@link #stripeEventId}'s real, database-enforced uniqueness (V21) is
 * what makes duplicate delivery safe, not merely an application-level check: a check-then-insert
 * race between two near-simultaneous deliveries of the same event id is closed by the second
 * insert failing with a {@code DataIntegrityViolationException}, which {@code
 * StripeWebhookService} catches and treats as "already handled" -- exactly {@code
 * LeadService}/{@code CrmSyncService}'s established duplicate-handling pattern.
 *
 * <p>Has no {@code updated_at} field the way {@code BaseAuditableEntity} entities do -- {@link
 * #processedAt} already records when this row was last meaningfully changed, and a webhook event
 * record is otherwise never edited outside {@code StripeWebhookService}'s own processing --
 * mirrors {@code LlmUsageRecord}'s identical reasoning.
 */
@Entity
@Table(name = "stripe_webhook_events", uniqueConstraints = {
        @UniqueConstraint(name = "uq_stripe_webhook_events_stripe_event_id", columnNames = "stripe_event_id"),
})
@EntityListeners(AuditingEntityListener.class)
public class StripeWebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotBlank
    @Size(max = 255)
    @Column(name = "stripe_event_id", nullable = false, length = 255)
    private String stripeEventId;

    @NotBlank
    @Size(max = 100)
    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private WebhookEventStatus status;

    @CreatedDate
    @Column(name = "received_at", nullable = false, updatable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Size(max = 500)
    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    public UUID getId() {
        return id;
    }

    public String getStripeEventId() {
        return stripeEventId;
    }

    public void setStripeEventId(String stripeEventId) {
        this.stripeEventId = stripeEventId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public WebhookEventStatus getStatus() {
        return status;
    }

    public void setStatus(WebhookEventStatus status) {
        this.status = status;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public LocalDateTime getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(LocalDateTime processedAt) {
        this.processedAt = processedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }
}
