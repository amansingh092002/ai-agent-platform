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
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * The mutable, "live" journey definition -- what the dashboard edits. Never read directly by
 * {@link JourneyExecutionRunner}: every {@link JourneyExecution} freezes a copy of this journey's
 * steps at start time (see {@link JourneyExecution#getStepsSnapshot()}), so editing a journey here
 * can never retroactively change an already-running execution's behavior (section 59's
 * determinism requirement). {@link #version} is bumped every time this journey's steps are
 * replaced, purely for display/audit -- the actual determinism guarantee comes from the frozen
 * snapshot, not from this counter.
 */
@Entity
@Table(name = "customer_journeys")
public class CustomerJourney extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotBlank
    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "description", length = 1000)
    private String description;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 40)
    private JourneyTriggerType triggerType;

    @NotNull
    @Column(name = "default_agent_id", nullable = false)
    private UUID defaultAgentId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** How long a single execution of this journey may remain active (section 33) -- an execution older than this is force-expired, never left running forever. */
    @Column(name = "max_duration_minutes", nullable = false)
    private int maxDurationMinutes = 43_200;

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

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public JourneyTriggerType getTriggerType() {
        return triggerType;
    }

    public void setTriggerType(JourneyTriggerType triggerType) {
        this.triggerType = triggerType;
    }

    public UUID getDefaultAgentId() {
        return defaultAgentId;
    }

    public void setDefaultAgentId(UUID defaultAgentId) {
        this.defaultAgentId = defaultAgentId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxDurationMinutes() {
        return maxDurationMinutes;
    }

    public void setMaxDurationMinutes(int maxDurationMinutes) {
        this.maxDurationMinutes = maxDurationMinutes;
    }

    public Long getVersion() {
        return version;
    }
}
