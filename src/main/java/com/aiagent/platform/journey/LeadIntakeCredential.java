package com.aiagent.platform.journey;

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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One organization's credential for the generic external lead intake endpoint (section 18/19).
 * Only the SHA-256 digest of the API key is stored, never the plaintext -- see {@link
 * LeadIntakeService}'s Javadoc for why a plain digest (rather than a salted/slow password hash)
 * is the correct, deliberate choice for a high-entropy random secret like this one, and for why
 * that digest is safe to index and look up by exact equality (unlike a per-request organization
 * id, which section 19 explicitly forbids trusting from the caller).
 */
@Entity
@Table(name = "lead_intake_credentials", uniqueConstraints = {
        @UniqueConstraint(name = "uq_lead_intake_credentials_organization", columnNames = "organization_id"),
        @UniqueConstraint(name = "uq_lead_intake_credentials_hashed_api_key", columnNames = "hashed_api_key"),
})
public class LeadIntakeCredential extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Column(name = "default_agent_id", nullable = false)
    private UUID defaultAgentId;

    @NotBlank
    @Column(name = "hashed_api_key", nullable = false, length = 64)
    private String hashedApiKey;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LeadIntakeCredentialStatus status = LeadIntakeCredentialStatus.ENABLED;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public UUID getDefaultAgentId() {
        return defaultAgentId;
    }

    public void setDefaultAgentId(UUID defaultAgentId) {
        this.defaultAgentId = defaultAgentId;
    }

    public String getHashedApiKey() {
        return hashedApiKey;
    }

    public void setHashedApiKey(String hashedApiKey) {
        this.hashedApiKey = hashedApiKey;
    }

    public LeadIntakeCredentialStatus getStatus() {
        return status;
    }

    public void setStatus(LeadIntakeCredentialStatus status) {
        this.status = status;
    }
}
