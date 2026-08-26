package com.aiagent.platform.analytics;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Optional, explicitly customer-configured estimated business value per outcome -- at most one
 * row per organization (lazily created on first write, mirroring {@code OrganizationBilling}'s
 * identical pattern), never auto-populated or inferred. A {@code null} value field means no
 * estimate is configured for that outcome; the analytics API must label anything computed from
 * these fields "Estimated value influenced," never "Actual revenue" (see the phase's own explicit
 * requirement) -- this class exists purely to hold the customer's own inputs, never to compute or
 * claim real revenue itself.
 */
@Entity
@Table(name = "organization_outcome_value_config", uniqueConstraints = {
        @UniqueConstraint(name = "uq_organization_outcome_value_config_organization", columnNames = "organization_id"),
})
public class OrganizationOutcomeValueConfig extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotBlank
    @Column(name = "currency", nullable = false, length = 10)
    private String currency = "USD";

    @Column(name = "estimated_value_per_lead")
    private BigDecimal estimatedValuePerLead;

    @Column(name = "estimated_value_per_appointment")
    private BigDecimal estimatedValuePerAppointment;

    @Column(name = "estimated_value_per_conversion")
    private BigDecimal estimatedValuePerConversion;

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

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getEstimatedValuePerLead() {
        return estimatedValuePerLead;
    }

    public void setEstimatedValuePerLead(BigDecimal estimatedValuePerLead) {
        this.estimatedValuePerLead = estimatedValuePerLead;
    }

    public BigDecimal getEstimatedValuePerAppointment() {
        return estimatedValuePerAppointment;
    }

    public void setEstimatedValuePerAppointment(BigDecimal estimatedValuePerAppointment) {
        this.estimatedValuePerAppointment = estimatedValuePerAppointment;
    }

    public BigDecimal getEstimatedValuePerConversion() {
        return estimatedValuePerConversion;
    }

    public void setEstimatedValuePerConversion(BigDecimal estimatedValuePerConversion) {
        this.estimatedValuePerConversion = estimatedValuePerConversion;
    }

    public Long getVersion() {
        return version;
    }
}
