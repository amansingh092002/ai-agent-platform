package com.aiagent.platform.guardrail;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Merges platform defaults ({@code app.guardrails.*}) + the organization's {@link
 * OrganizationGuardrailPolicy} (if any) + the agent's {@link AgentGuardrailPolicy} (if any) into
 * one {@link EffectiveGuardrailPolicy} -- the ONLY place this merge happens (see the phase's own
 * "define an explicit precedence order" requirement).
 *
 * <p><strong>List-shaped fields (blocked/escalation topics, forbidden output phrases, blocked
 * email domains) UNION across all three levels</strong> -- a restriction added at any level can
 * never be removed by a more specific level; this is what makes "the LLM/agent/organization
 * cannot override a higher-priority policy toward more permissive" concretely true for these
 * fields. <strong>Scalar fields use the most specific non-null value</strong> (agent overrides
 * organization overrides the platform default) -- a simple override chain, not a strictness
 * comparison, since "which number is stricter" is not always well-defined (see the phase's
 * distinct decision-precedence rule in {@link GuardrailEngine}, which IS always resolved toward
 * the stricter action).
 *
 * <p>Neither organization nor agent needing a row is the common case (see the lazy-provisioning
 * pattern in {@code OrganizationGuardrailPolicy}'s Javadoc) -- this resolver treats a missing row
 * as "no override at that level," never as an error.
 */
@Component
public class GuardrailPolicyResolver {

    private final OrganizationGuardrailPolicyRepository organizationPolicyRepository;
    private final AgentGuardrailPolicyRepository agentPolicyRepository;
    private final ObjectMapper objectMapper;
    private final int defaultMaxResponseLength;
    private final int defaultMaxEmailRecipients;
    private final PolicyDecisionAction defaultPiiAction;
    private final PolicyDecisionAction defaultPromptInjectionAction;
    private final List<String> platformBlockedTopics;
    private final List<String> platformEscalationTopics;

    public GuardrailPolicyResolver(
            OrganizationGuardrailPolicyRepository organizationPolicyRepository,
            AgentGuardrailPolicyRepository agentPolicyRepository,
            ObjectMapper objectMapper,
            @Value("${app.guardrails.default-max-response-length:4000}") int defaultMaxResponseLength,
            @Value("${app.guardrails.default-max-email-recipients:1}") int defaultMaxEmailRecipients,
            @Value("${app.guardrails.default-pii-action:REDACT}") PolicyDecisionAction defaultPiiAction,
            @Value("${app.guardrails.default-prompt-injection-action:ALLOW}") PolicyDecisionAction defaultPromptInjectionAction,
            @Value("#{'${app.guardrails.platform-blocked-topics:}'.split(',')}") List<String> platformBlockedTopics,
            @Value("#{'${app.guardrails.platform-escalation-topics:}'.split(',')}") List<String> platformEscalationTopics) {
        this.organizationPolicyRepository = organizationPolicyRepository;
        this.agentPolicyRepository = agentPolicyRepository;
        this.objectMapper = objectMapper;
        this.defaultMaxResponseLength = defaultMaxResponseLength;
        this.defaultMaxEmailRecipients = defaultMaxEmailRecipients;
        this.defaultPiiAction = defaultPiiAction;
        this.defaultPromptInjectionAction = defaultPromptInjectionAction;
        this.platformBlockedTopics = cleanList(platformBlockedTopics);
        this.platformEscalationTopics = cleanList(platformEscalationTopics);
    }

    public EffectiveGuardrailPolicy resolve(UUID organizationId, UUID agentId) {
        Optional<OrganizationGuardrailPolicy> org = organizationPolicyRepository.findByOrganizationId(organizationId);
        Optional<AgentGuardrailPolicy> agent = agentId == null ? Optional.empty() : agentPolicyRepository.findByAgentId(agentId);

        List<String> blockedTopics = union(platformBlockedTopics, readList(org.map(OrganizationGuardrailPolicy::getBlockedTopicsJson)), readList(agent.map(AgentGuardrailPolicy::getBlockedTopicsJson)));
        List<String> escalationTopics = union(platformEscalationTopics, readList(org.map(OrganizationGuardrailPolicy::getEscalationTopicsJson)), readList(agent.map(AgentGuardrailPolicy::getEscalationTopicsJson)));
        List<String> forbiddenOutputPhrases = union(List.of(), readList(org.map(OrganizationGuardrailPolicy::getForbiddenOutputPhrasesJson)), List.of());
        List<String> blockedEmailDomains = union(List.of(), readList(org.map(OrganizationGuardrailPolicy::getBlockedEmailDomainsJson)), List.of());

        PolicyDecisionAction piiAction = firstNonNull(agent.map(AgentGuardrailPolicy::getPiiAction).orElse(null), org.map(OrganizationGuardrailPolicy::getPiiAction).orElse(null), defaultPiiAction);
        int maxResponseLength = firstNonNull(agent.map(AgentGuardrailPolicy::getMaxResponseLength).orElse(null), org.map(OrganizationGuardrailPolicy::getMaxResponseLength).orElse(null), defaultMaxResponseLength);
        int maxEmailRecipients = firstNonNull(org.map(OrganizationGuardrailPolicy::getMaxEmailRecipients).orElse(null), defaultMaxEmailRecipients);
        boolean transferToHumanEnabled = firstNonNull(agent.map(AgentGuardrailPolicy::getTransferToHumanEnabled).orElse(null), org.map(OrganizationGuardrailPolicy::getTransferToHumanEnabled).orElse(null), Boolean.TRUE);
        boolean requireApprovalForAllTools = firstNonNull(agent.map(AgentGuardrailPolicy::getRequireApprovalForAllTools).orElse(null), org.map(OrganizationGuardrailPolicy::getRequireApprovalForAllTools).orElse(null), Boolean.FALSE);
        PolicyDecisionAction promptInjectionAction = firstNonNull(org.map(OrganizationGuardrailPolicy::getPromptInjectionAction).orElse(null), defaultPromptInjectionAction);

        boolean businessHoursEnabled = firstNonNull(org.map(OrganizationGuardrailPolicy::getBusinessHoursEnabled).orElse(null), Boolean.FALSE);
        String businessHoursStart = org.map(OrganizationGuardrailPolicy::getBusinessHoursStart).orElse("09:00");
        String businessHoursEnd = org.map(OrganizationGuardrailPolicy::getBusinessHoursEnd).orElse("18:00");
        String businessHoursTimezone = org.map(OrganizationGuardrailPolicy::getBusinessHoursTimezone).orElse("UTC");
        String requiredDisclaimer = org.map(OrganizationGuardrailPolicy::getRequiredDisclaimer).orElse(null);

        return new EffectiveGuardrailPolicy(
                blockedTopics, escalationTopics, piiAction, forbiddenOutputPhrases, requiredDisclaimer, maxResponseLength,
                maxEmailRecipients, blockedEmailDomains, transferToHumanEnabled, businessHoursEnabled, businessHoursStart,
                businessHoursEnd, businessHoursTimezone, requireApprovalForAllTools, promptInjectionAction);
    }

    @SafeVarargs
    private List<String> union(List<String>... lists) {
        Set<String> merged = new LinkedHashSet<>();
        for (List<String> list : lists) {
            merged.addAll(list);
        }
        return List.copyOf(merged);
    }

    private List<String> readList(Optional<String> json) {
        if (json.isEmpty() || json.get().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json.get(), objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private List<String> cleanList(List<String> raw) {
        List<String> cleaned = new ArrayList<>();
        for (String value : raw) {
            if (value != null && !value.isBlank()) {
                cleaned.add(value.trim());
            }
        }
        return cleaned;
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
