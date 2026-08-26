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
 * One organization's guardrail configuration -- created lazily on first write (see {@link
 * GuardrailService#updateOrganizationPolicy}), mirroring {@code OrganizationBilling}'s
 * established "provisioning is lazy" pattern; an organization with no row here is simply
 * governed by platform defaults (see {@code GuardrailPolicyResolver}), not a hardcoded FREE-tier
 * equivalent. List-shaped fields ({@code blockedTopics}/{@code escalationTopics}/{@code
 * forbiddenOutputPhrases}/{@code blockedEmailDomains}) are stored as JSON text columns rather
 * than child tables -- see the phase's own "prefer JSON columns only where schema rigidity would
 * cause unnecessary complexity" permission; every other field is a typed column.
 *
 * <p><strong>Precedence:</strong> see {@code GuardrailPolicyResolver}'s Javadoc -- list-shaped
 * fields UNION with platform/agent-level values (restrictions only ever accumulate); scalar
 * fields here override the platform default unless {@link AgentGuardrailPolicy} further
 * overrides them.
 */
@Entity
@Table(name = "organization_guardrail_policies")
public class OrganizationGuardrailPolicy extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false, unique = true)
    private UUID organizationId;

    @Column(name = "blocked_topics_json", columnDefinition = "text")
    private String blockedTopicsJson;

    @Column(name = "escalation_topics_json", columnDefinition = "text")
    private String escalationTopicsJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "pii_action", length = 20)
    private PolicyDecisionAction piiAction;

    @Column(name = "forbidden_output_phrases_json", columnDefinition = "text")
    private String forbiddenOutputPhrasesJson;

    @Column(name = "required_disclaimer", length = 500)
    private String requiredDisclaimer;

    @Column(name = "max_response_length")
    private Integer maxResponseLength;

    @Column(name = "max_email_recipients")
    private Integer maxEmailRecipients;

    @Column(name = "blocked_email_domains_json", columnDefinition = "text")
    private String blockedEmailDomainsJson;

    @Column(name = "transfer_to_human_enabled")
    private Boolean transferToHumanEnabled;

    @Column(name = "business_hours_enabled")
    private Boolean businessHoursEnabled;

    @Column(name = "business_hours_start", length = 5)
    private String businessHoursStart;

    @Column(name = "business_hours_end", length = 5)
    private String businessHoursEnd;

    @Column(name = "business_hours_timezone", length = 60)
    private String businessHoursTimezone;

    @Column(name = "require_approval_for_all_tools")
    private Boolean requireApprovalForAllTools;

    @Enumerated(EnumType.STRING)
    @Column(name = "prompt_injection_action", length = 20)
    private PolicyDecisionAction promptInjectionAction;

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

    public String getForbiddenOutputPhrasesJson() {
        return forbiddenOutputPhrasesJson;
    }

    public void setForbiddenOutputPhrasesJson(String forbiddenOutputPhrasesJson) {
        this.forbiddenOutputPhrasesJson = forbiddenOutputPhrasesJson;
    }

    public String getRequiredDisclaimer() {
        return requiredDisclaimer;
    }

    public void setRequiredDisclaimer(String requiredDisclaimer) {
        this.requiredDisclaimer = requiredDisclaimer;
    }

    public Integer getMaxResponseLength() {
        return maxResponseLength;
    }

    public void setMaxResponseLength(Integer maxResponseLength) {
        this.maxResponseLength = maxResponseLength;
    }

    public Integer getMaxEmailRecipients() {
        return maxEmailRecipients;
    }

    public void setMaxEmailRecipients(Integer maxEmailRecipients) {
        this.maxEmailRecipients = maxEmailRecipients;
    }

    public String getBlockedEmailDomainsJson() {
        return blockedEmailDomainsJson;
    }

    public void setBlockedEmailDomainsJson(String blockedEmailDomainsJson) {
        this.blockedEmailDomainsJson = blockedEmailDomainsJson;
    }

    public Boolean getTransferToHumanEnabled() {
        return transferToHumanEnabled;
    }

    public void setTransferToHumanEnabled(Boolean transferToHumanEnabled) {
        this.transferToHumanEnabled = transferToHumanEnabled;
    }

    public Boolean getBusinessHoursEnabled() {
        return businessHoursEnabled;
    }

    public void setBusinessHoursEnabled(Boolean businessHoursEnabled) {
        this.businessHoursEnabled = businessHoursEnabled;
    }

    public String getBusinessHoursStart() {
        return businessHoursStart;
    }

    public void setBusinessHoursStart(String businessHoursStart) {
        this.businessHoursStart = businessHoursStart;
    }

    public String getBusinessHoursEnd() {
        return businessHoursEnd;
    }

    public void setBusinessHoursEnd(String businessHoursEnd) {
        this.businessHoursEnd = businessHoursEnd;
    }

    public String getBusinessHoursTimezone() {
        return businessHoursTimezone;
    }

    public void setBusinessHoursTimezone(String businessHoursTimezone) {
        this.businessHoursTimezone = businessHoursTimezone;
    }

    public Boolean getRequireApprovalForAllTools() {
        return requireApprovalForAllTools;
    }

    public void setRequireApprovalForAllTools(Boolean requireApprovalForAllTools) {
        this.requireApprovalForAllTools = requireApprovalForAllTools;
    }

    public PolicyDecisionAction getPromptInjectionAction() {
        return promptInjectionAction;
    }

    public void setPromptInjectionAction(PolicyDecisionAction promptInjectionAction) {
        this.promptInjectionAction = promptInjectionAction;
    }

    public Long getVersion() {
        return version;
    }
}
