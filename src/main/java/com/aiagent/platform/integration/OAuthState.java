package com.aiagent.platform.integration;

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

/**
 * A short-lived, single-use server-side token defending ANY third-party OAuth callback in this
 * application: {@link #id} (a random {@link UUID}, backed by {@link java.security.SecureRandom}
 * -- genuinely unpredictable) IS the {@code state} value handed to the external provider and
 * echoed back on its callback. The callback trusts only what is stored here (organization/user)
 * to resolve which organization the connection belongs to -- never a value the frontend or the
 * callback request itself supplies.
 *
 * <p>Provider-agnostic by design -- originally built for Google Calendar (Phase F), and reused
 * as-is for HubSpot (Phase H) rather than duplicated, per that phase's own explicit "reuse the
 * OAuth-state security pattern proven during Google Calendar integration" requirement. {@link
 * #provider} is a plain, unconstrained label (e.g. {@code "GOOGLE"}, {@code "HUBSPOT"}) purely for
 * audit/debugging -- it is never used to scope a lookup (every lookup is by {@link #id} alone,
 * see {@code OAuthStateRepository#claim}), so a new integration never needs a schema or code
 * change here to start creating its own states.
 *
 * <p>Append-only except for the single {@link #consumedAt} write that marks it used -- like
 * {@code AuditLog}, this does not extend {@code BaseAuditableEntity} since it has no ongoing
 * {@code updated_at} concept.
 */
@Entity
@Table(name = "oauth_states")
@EntityListeners(AuditingEntityListener.class)
public class OAuthState {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getConsumedAt() {
        return consumedAt;
    }

    public void setConsumedAt(LocalDateTime consumedAt) {
        this.consumedAt = consumedAt;
    }
}
