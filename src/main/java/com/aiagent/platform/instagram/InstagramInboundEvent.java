package com.aiagent.platform.instagram;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/** Mirrors {@code WhatsAppInboundEvent} exactly -- an append-only idempotency ledger row, never updated after insert. See {@code InstagramInboundEventRepository#insertIfAbsent} for the entire enforcement mechanism. */
@Entity
@Table(name = "instagram_inbound_events")
@EntityListeners(AuditingEntityListener.class)
public class InstagramInboundEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "provider_message_id", nullable = false, length = 255)
    private String providerMessageId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "instagram_business_account_id", length = 255)
    private String instagramBusinessAccountId;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public void setProviderMessageId(String providerMessageId) {
        this.providerMessageId = providerMessageId;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public String getInstagramBusinessAccountId() {
        return instagramBusinessAccountId;
    }

    public void setInstagramBusinessAccountId(String instagramBusinessAccountId) {
        this.instagramBusinessAccountId = instagramBusinessAccountId;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(LocalDateTime receivedAt) {
        this.receivedAt = receivedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
