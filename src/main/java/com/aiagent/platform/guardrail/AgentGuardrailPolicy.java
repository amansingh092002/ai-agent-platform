package com.aiagent.platform.guardrail;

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
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One agent's guardrail OVERRIDES -- a deliberately trimmed subset of {@link
 * OrganizationGuardrailPolicy}'s fields (see the phase's own "do not allow configuration
 * explosion" requirement): the settings with clear per-agent business value (a healthcare agent
 * needs stricter blocked/escalation topics than a real-estate agent on the same organization).
 * Business-hours/email-domain/disclaimer policy stays organization-wide only in this phase.
 *
 * <p>Every field is nullable -- {@code null} means "inherit the organization's value" (or the
 * platform default if the organization has none either), never "disabled." See {@code
 * GuardrailPolicyResolver} for the exact merge.
 */
@Entity
@Table(name = "agent_guardrail_policies")
public class AgentGuardrailPolicy extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "agent_id", nullable = false, unique = true)
    private UUID agentId;

    @Column(name = "blocked_topics_json", columnDefinition = "text")
    private String blockedTopicsJson;

    @Column(name = "escalation_topics_json", columnDefinition = "text")
    private String escalationTopicsJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "pii_action", length = 20)
    private PolicyDecisionAction piiAction;

    @Column(name = "max_response_length")
    private Integer maxResponseLength;

    @Column(name = "require_approval_for_all_tools")
    private Boolean requireApprovalForAllTools;

    @Column(name = "transfer_to_human_enabled")
    private Boolean transferToHumanEnabled;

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

    public String getBlockedTopicsJson() {
        return blockedTopicsJson;
    }

    public void setBlockedTopicsJson(String blockedTopicsJson) {
        this.blockedTopicsJson = blockedTopicsJson;
    }

    public String getEscalationTopicsJson() {
        return escalationTopicsJson;
    }

    public void setEscalationTopicsJson(String escalationTopicsJson) {
        this.escalationTopicsJson = escalationTopicsJson;
    }

    public PolicyDecisionAction getPiiAction() {
        return piiAction;
    }

    public void setPiiAction(PolicyDecisionAction piiAction) {
        this.piiAction = piiAction;
    }

    public Integer getMaxResponseLength() {
        return maxResponseLength;
    }

    public void setMaxResponseLength(Integer maxResponseLength) {
        this.maxResponseLength = maxResponseLength;
    }

    public Boolean getRequireApprovalForAllTools() {
        return requireApprovalForAllTools;
    }

    public void setRequireApprovalForAllTools(Boolean requireApprovalForAllTools) {
        this.requireApprovalForAllTools = requireApprovalForAllTools;
    }

    public Boolean getTransferToHumanEnabled() {
        return transferToHumanEnabled;
    }

    public void setTransferToHumanEnabled(Boolean transferToHumanEnabled) {
        this.transferToHumanEnabled = transferToHumanEnabled;
    }

    public Long getVersion() {
        return version;
    }
}
