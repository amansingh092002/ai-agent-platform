package com.aiagent.platform.admin;

import com.aiagent.platform.auth.User;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.rbac.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * A pending client-onboarding invitation (Phase R1.1) -- an ADMIN creates one when onboarding a
 * new business ({@code ClientOnboardingService#createClient}); the recipient consumes it once, by
 * setting their own password, to activate a CLIENT account. Mirrors {@code PasswordResetToken}'s
 * exact security shape deliberately: only the SHA-256 hash of the raw token is ever persisted
 * (see {@code TokenHasher}), single-use via {@link #consumedAt}, and time-limited via {@link
 * #expiresAt} -- this is the same, already-proven pattern, not a second invention.
 *
 * <p>{@link #email}/{@link #organization}/{@link #role} are fixed at creation time and never
 * change: the token can only ever activate the exact account this ADMIN intended, in the exact
 * organization and with the exact organization role specified at invitation time. {@link
 * #invitedBy} is never resolved from client input -- it is always the authenticated ADMIN who
 * called {@code createClient}, purely for audit purposes.
 */
@Entity
@Table(name = "client_invitations")
@EntityListeners(AuditingEntityListener.class)
public class ClientInvitation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotBlank
    @Email
    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    /** The organization role (e.g. OWNER) the invited client receives once they accept -- never a platform role. */
    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invited_by_user_id", nullable = false)
    private User invitedBy;

    @NotBlank
    @Column(name = "token_hash", nullable = false, length = 255, unique = true)
    private String tokenHash;

    @NotNull
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "canceled_at")
    private LocalDateTime canceledAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Organization getOrganization() {
        return organization;
    }

    public void setOrganization(Organization organization) {
        this.organization = organization;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public User getInvitedBy() {
        return invitedBy;
    }

    public void setInvitedBy(User invitedBy) {
        this.invitedBy = invitedBy;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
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

    public LocalDateTime getCanceledAt() {
        return canceledAt;
    }

    public void setCanceledAt(LocalDateTime canceledAt) {
        this.canceledAt = canceledAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public boolean isPending() {
        return consumedAt == null && canceledAt == null && expiresAt.isAfter(LocalDateTime.now());
    }
}
