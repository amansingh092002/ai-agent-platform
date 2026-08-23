package com.aiagent.platform.llm;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One quota configuration per organization ({@code UNIQUE(organization_id)}). No row for an
 * organization means no allowance: {@code LlmUsageGuard} fails closed for an organization with
 * no configured quota -- unlimited unmetered usage is never the default.
 *
 * <p>{@link #version} guards against two concurrent {@code PATCH .../quota} admin edits
 * silently lost-updating each other (optimistic locking -- {@code QuotaService.updateQuota}
 * always reads and writes this row within a single transaction, so the version Hibernate checks
 * at flush time is always the one loaded during that same request, not one the client has to
 * round-trip). This is independent of, and does not conflict with, the pessimistic {@code
 * SELECT ... FOR UPDATE} row lock {@code LlmUsageGuard} takes on this same table during the
 * request-quota check -- that lock never modifies this entity's own columns, only rows in
 * {@code llm_usage_records}.
 */
@Entity
@Table(name = "organization_llm_quotas")
public class OrganizationLlmQuota extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @NotNull
    @Column(name = "organization_id", nullable = false, unique = true)
    private UUID organizationId;

    @NotNull
    @Min(0)
    @Column(name = "monthly_token_limit", nullable = false)
    private Long monthlyTokenLimit;

    @NotNull
    @Min(0)
    @Column(name = "monthly_request_limit", nullable = false)
    private Integer monthlyRequestLimit;

    @Min(0)
    @Column(name = "daily_request_limit")
    private Integer dailyRequestLimit;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    public UUID getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public Long getMonthlyTokenLimit() {
        return monthlyTokenLimit;
    }

    public void setMonthlyTokenLimit(Long monthlyTokenLimit) {
        this.monthlyTokenLimit = monthlyTokenLimit;
    }

    public Integer getMonthlyRequestLimit() {
        return monthlyRequestLimit;
    }

    public void setMonthlyRequestLimit(Integer monthlyRequestLimit) {
        this.monthlyRequestLimit = monthlyRequestLimit;
    }

    public Integer getDailyRequestLimit() {
        return dailyRequestLimit;
    }

    public void setDailyRequestLimit(Integer dailyRequestLimit) {
        this.dailyRequestLimit = dailyRequestLimit;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
