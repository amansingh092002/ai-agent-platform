package com.aiagent.platform.instagram;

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
 * One organization's connection to an Instagram professional account via Meta's Instagram
 * Messaging API. At most one row per {@code organizationId} -- reconnecting updates this row
 * rather than creating a second, ambiguous one (see {@code InstagramOAuthService#persistConnection}),
 * mirroring {@code OrganizationWhatsAppConnection} exactly.
 *
 * <p>{@link #instagramBusinessAccountId} is GLOBALLY unique (a real DB constraint, see the V30
 * migration) -- it is Meta's own routing key for inbound webhook events (the {@code messaging[].recipient.id}
 * field), and {@code InstagramChannelAgentRouter} trusts this uniqueness to resolve exactly one
 * tenant from it. A customer message can never carry or influence which row this resolves to.
 *
 * <p>{@link #encryptedAccessToken} is opaque, AES-GCM-encrypted ciphertext (see {@code
 * InstagramCredentialStore}) -- this class never holds a plaintext token in a field. {@link
 * #toString()} is deliberately left as {@code Object}'s default so accidental logging of this
 * entity can never leak ciphertext.
 *
 * <p>{@link #defaultAgentId} must always be validated same-organization by the caller (see
 * {@code InstagramConnectionService#setDefaultAgent}) -- the FK itself only guarantees the agent
 * exists somewhere, not that it belongs to this organization.
 *
 * <p>Deliberately does NOT carry a {@code pageId} field: this phase targets "Instagram API with
 * Instagram Login," which authorizes directly against the Instagram professional account and
 * does not require a connected Facebook Page (unlike the older "Instagram API with Facebook
 * Login" product) -- see the README's "Meta API decision" section for the full reasoning and the
 * documented assumption this rests on.
 */
@Entity
@Table(name = "instagram_connections", uniqueConstraints = {
        @UniqueConstraint(name = "uq_instagram_connections_organization", columnNames = "organization_id"),
        @UniqueConstraint(name = "uq_instagram_connections_business_account_id", columnNames = "instagram_business_account_id")
})
public class OrganizationInstagramConnection extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "instagram_business_account_id", length = 255)
    private String instagramBusinessAccountId;

    @Column(name = "username", length = 255)
    private String username;

    @Column(name = "display_name", length = 255)
    private String displayName;

    @Column(name = "encrypted_access_token", columnDefinition = "text")
    private String encryptedAccessToken;

    @Column(name = "default_agent_id")
    private UUID defaultAgentId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private InstagramConnectionStatus status;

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

    public String getInstagramBusinessAccountId() {
        return instagramBusinessAccountId;
    }

    public void setInstagramBusinessAccountId(String instagramBusinessAccountId) {
        this.instagramBusinessAccountId = instagramBusinessAccountId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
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

    public InstagramConnectionStatus getStatus() {
        return status;
    }

    public void setStatus(InstagramConnectionStatus status) {
        this.status = status;
    }

    public Long getVersion() {
        return version;
    }
}
