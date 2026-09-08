package com.aiagent.platform.auth;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * A global authentication identity. Deliberately carries no organization_id: authentication
 * identity is org-independent, and {@code organization_members} remains solely responsible
 * for connecting a user to an organization.
 *
 * <p>Carries no ORGANIZATION-scoped roles/authorities of its own. Every organization-level
 * authorization decision in this system is organization-scoped and flows through {@code
 * OrganizationMembershipService.requirePermission} against a user's {@code OrganizationMember}
 * (see that class's Javadoc for the full chain). A prior global {@code user_roles} join table
 * existed here but was never consulted by any authorization check -- see {@code
 * V12__drop_disconnected_user_roles.sql} for its removal. {@link #platformRole} (Phase R1.1) is
 * the one deliberate exception: a platform-wide, non-organization-scoped classification of which
 * product experience (Admin UI vs. Client UI) this user receives -- see {@link PlatformRole}'s
 * Javadoc for why this is a genuinely separate concept from organization role/permissions.
 */
@Entity
@Table(name = "users")
public class User extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    /**
     * A stable, database-generated BIGINT identity, bridging this UUID-keyed entity to the
     * pre-existing, intentionally FK-less {@code organization_members.user_id} /
     * {@code audit_logs.user_id} columns (see V1, V5 migrations). Never set by the
     * application -- Postgres assigns it via {@code GENERATED ALWAYS AS IDENTITY}.
     */
    @Generated(event = EventType.INSERT)
    @Column(name = "numeric_id", insertable = false, updatable = false, nullable = false, unique = true)
    private Long numericId;

    @NotBlank
    @Size(max = 100)
    @Column(name = "username", nullable = false, length = 100, unique = true)
    private String username;

    @NotBlank
    @Email
    @Size(max = 255)
    @Column(name = "email", nullable = false, length = 255, unique = true)
    private String email;

    @NotBlank
    @Size(max = 255)
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "account_non_locked", nullable = false)
    private boolean accountNonLocked = true;

    /** Defaults to CLIENT both here and at the DB level (see V35) -- every existing call site
     * that never sets this explicitly (registration, every pre-R1.1 user) becomes CLIENT, never
     * accidentally ADMIN. */
    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "platform_role", nullable = false, length = 20)
    private PlatformRole platformRole = PlatformRole.CLIENT;

    public UUID getId() {
        return id;
    }

    public Long getNumericId() {
        return numericId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isAccountNonLocked() {
        return accountNonLocked;
    }

    public void setAccountNonLocked(boolean accountNonLocked) {
        this.accountNonLocked = accountNonLocked;
    }

    public PlatformRole getPlatformRole() {
        return platformRole;
    }

    public void setPlatformRole(PlatformRole platformRole) {
        this.platformRole = platformRole;
    }
}
