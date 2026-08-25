package com.aiagent.platform.tool;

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
 * Per-agent enablement (and optional configuration) of exactly one platform tool -- the
 * persistence side of Phase D's "Organization -&gt; Agent -&gt; Enabled Tools" model. {@link
 * #toolName} is a plain string, never a foreign key: the set of real tools is the {@link
 * ToolRegistry} (Spring-managed beans), not a database table, so there is nothing to join
 * against here -- {@code AgentToolService} is the one place that validates a {@code toolName}
 * against the registry before a row referencing it is ever written.
 *
 * <p>Absence of a row for a given {@code (agentId, toolName)} pair means "not enabled" -- the
 * same convention {@code AgentKnowledgeBase} uses for attachment. A row's {@link #enabled} flag
 * (rather than row presence alone) additionally lets a tool's {@link #configurationJson} be
 * saved and preserved even while the tool is temporarily disabled.
 *
 * <p>{@link #configurationJson} is validated by {@code AgentToolService} against the tool's own
 * {@link ToolMetadata#configurationSchema()} using the same {@link ToolArgumentValidator} tool
 * call arguments go through -- it must never be used to store raw provider credentials/API keys
 * (see {@code ToolMetadata}'s Javadoc); a future phase needing real third-party credentials must
 * use a dedicated secret-management mechanism, not this column.
 */
@Entity
@Table(name = "agent_tools", uniqueConstraints = @jakarta.persistence.UniqueConstraint(columnNames = {"agent_id", "tool_name"}))
public class AgentTool extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotBlank
    @Column(name = "tool_name", nullable = false, length = 150)
    private String toolName;

    @NotNull
    @Column(name = "enabled", nullable = false)
    private Boolean enabled;

    @Column(name = "configuration_json", columnDefinition = "text")
    private String configurationJson;

    /**
     * Explicit per-agent override of {@link ToolPolicyEngine}'s risk-based default -- {@code
     * null} (the common case) means "use the safe default for this tool's {@code ToolRiskLevel}."
     * See {@link ToolPolicyEngine} for the full resolution order; this column is never read
     * directly by anything except that class.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "policy", length = 30)
    private ToolExecutionPolicy policy;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getConfigurationJson() {
        return configurationJson;
    }

    public void setConfigurationJson(String configurationJson) {
        this.configurationJson = configurationJson;
    }

    public Long getVersion() {
        return version;
    }

    public ToolExecutionPolicy getPolicy() {
        return policy;
    }

    public void setPolicy(ToolExecutionPolicy policy) {
        this.policy = policy;
    }
}
