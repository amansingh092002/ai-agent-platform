package com.aiagent.platform.guardrail;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Organization-scoped, permission-checked facade over guardrail configuration -- the only class
 * a {@code GuardrailController} talks to, and the only class that writes {@link
 * OrganizationGuardrailPolicy}/{@link AgentGuardrailPolicy} rows (lazy-created on first update,
 * mirroring {@code BillingService#getOrCreateBilling}'s established pattern -- see {@link
 * OrganizationGuardrailPolicy}'s Javadoc). Reads never write: a request that only wants to view
 * current configuration and finds no row simply reflects the platform defaults.
 *
 * <p>Guardrail configuration is sensitive -- {@code GUARDRAIL_VIEW} covers reads, {@code
 * GUARDRAIL_MANAGE} covers writes, both checked via the existing {@code
 * OrganizationMembershipService.requirePermission} (never {@code @PreAuthorize}), matching every
 * other permission-gated service in this codebase.
 */
@Service
public class GuardrailService {

    private static final String PERMISSION_GUARDRAIL_VIEW = "GUARDRAIL_VIEW";
    private static final String PERMISSION_GUARDRAIL_MANAGE = "GUARDRAIL_MANAGE";

    private final OrganizationGuardrailPolicyRepository organizationPolicyRepository;
    private final AgentGuardrailPolicyRepository agentPolicyRepository;
    private final AgentRepository agentRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public GuardrailService(
            OrganizationGuardrailPolicyRepository organizationPolicyRepository,
            AgentGuardrailPolicyRepository agentPolicyRepository,
            AgentRepository agentRepository,
            OrganizationMembershipService organizationMembershipService,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.organizationPolicyRepository = organizationPolicyRepository;
        this.agentPolicyRepository = agentPolicyRepository;
        this.agentRepository = agentRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public Optional<OrganizationGuardrailPolicy> getOrganizationPolicy(UUID organizationId, Long userId) {
        requireView(organizationId, userId);
        return organizationPolicyRepository.findByOrganizationId(organizationId);
    }

    public OrganizationGuardrailPolicy updateOrganizationPolicy(UUID organizationId, Long userId, OrganizationPolicyUpdate update) {
        requireManage(organizationId, userId);
        return transactionTemplate.execute(status -> {
            OrganizationGuardrailPolicy policy = organizationPolicyRepository.findByOrganizationId(organizationId)
                    .orElseGet(() -> {
                        OrganizationGuardrailPolicy created = new OrganizationGuardrailPolicy();
                        created.setOrganizationId(organizationId);
                        return created;
                    });
            policy.setBlockedTopicsJson(writeList(update.blockedTopics()));
            policy.setEscalationTopicsJson(writeList(update.escalationTopics()));
            policy.setPiiAction(update.piiAction());
            policy.setForbiddenOutputPhrasesJson(writeList(update.forbiddenOutputPhrases()));
            policy.setRequiredDisclaimer(update.requiredDisclaimer());
            policy.setMaxResponseLength(update.maxResponseLength());
            policy.setMaxEmailRecipients(update.maxEmailRecipients());
            policy.setBlockedEmailDomainsJson(writeList(update.blockedEmailDomains()));
            policy.setTransferToHumanEnabled(update.transferToHumanEnabled());
            policy.setBusinessHoursEnabled(update.businessHoursEnabled());
            policy.setBusinessHoursStart(update.businessHoursStart());
            policy.setBusinessHoursEnd(update.businessHoursEnd());
            policy.setBusinessHoursTimezone(update.businessHoursTimezone());
            policy.setRequireApprovalForAllTools(update.requireApprovalForAllTools());
            policy.setPromptInjectionAction(update.promptInjectionAction());
            return organizationPolicyRepository.save(policy);
        });
    }

    public Optional<AgentGuardrailPolicy> getAgentPolicy(UUID organizationId, UUID agentId, Long userId) {
        requireView(organizationId, userId);
        requireAgentInOrganization(organizationId, agentId);
        return agentPolicyRepository.findByAgentId(agentId);
    }

    public AgentGuardrailPolicy updateAgentPolicy(UUID organizationId, UUID agentId, Long userId, AgentPolicyUpdate update) {
        requireManage(organizationId, userId);
        requireAgentInOrganization(organizationId, agentId);
        return transactionTemplate.execute(status -> {
            AgentGuardrailPolicy policy = agentPolicyRepository.findByAgentId(agentId)
                    .orElseGet(() -> {
                        AgentGuardrailPolicy created = new AgentGuardrailPolicy();
                        created.setAgentId(agentId);
                        return created;
                    });
            policy.setBlockedTopicsJson(writeList(update.blockedTopics()));
            policy.setEscalationTopicsJson(writeList(update.escalationTopics()));
            policy.setPiiAction(update.piiAction());
            policy.setMaxResponseLength(update.maxResponseLength());
            policy.setRequireApprovalForAllTools(update.requireApprovalForAllTools());
            policy.setTransferToHumanEnabled(update.transferToHumanEnabled());
            return agentPolicyRepository.save(policy);
        });
    }

    private void requireAgentInOrganization(UUID organizationId, UUID agentId) {
        Agent agent = agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
        if (!agent.getOrganizationId().equals(organizationId)) {
            throw new AgentNotFoundException();
        }
    }

    private void requireView(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_GUARDRAIL_VIEW);
    }

    private void requireManage(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_GUARDRAIL_MANAGE);
    }

    private String writeList(List<String> values) {
        if (values == null) {
            return null;
        }
        return objectMapper.writeValueAsString(values);
    }

    public List<String> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    public record OrganizationPolicyUpdate(
            List<String> blockedTopics,
            List<String> escalationTopics,
            PolicyDecisionAction piiAction,
            List<String> forbiddenOutputPhrases,
            String requiredDisclaimer,
            Integer maxResponseLength,
            Integer maxEmailRecipients,
            List<String> blockedEmailDomains,
            Boolean transferToHumanEnabled,
            Boolean businessHoursEnabled,
            String businessHoursStart,
            String businessHoursEnd,
            String businessHoursTimezone,
            Boolean requireApprovalForAllTools,
            PolicyDecisionAction promptInjectionAction) {
    }

    public record AgentPolicyUpdate(
            List<String> blockedTopics,
            List<String> escalationTopics,
            PolicyDecisionAction piiAction,
            Integer maxResponseLength,
            Boolean requireApprovalForAllTools,
            Boolean transferToHumanEnabled) {
    }
}
