package com.aiagent.platform.guardrail;

import java.util.List;

/**
 * The fully-resolved policy {@link GuardrailEngine} actually reads -- never persisted itself,
 * built fresh per check by {@link GuardrailPolicyResolver} from platform defaults + the
 * organization's row + the agent's row. See {@link GuardrailPolicyResolver}'s Javadoc for the
 * exact merge rule (list fields union; scalar fields use the most specific non-null value).
 */
public record EffectiveGuardrailPolicy(
        List<String> blockedTopics,
        List<String> escalationTopics,
        PolicyDecisionAction piiAction,
        List<String> forbiddenOutputPhrases,
        String requiredDisclaimer,
        int maxResponseLength,
        int maxEmailRecipients,
        List<String> blockedEmailDomains,
        boolean transferToHumanEnabled,
        boolean businessHoursEnabled,
        String businessHoursStart,
        String businessHoursEnd,
        String businessHoursTimezone,
        boolean requireApprovalForAllTools,
        PolicyDecisionAction promptInjectionAction) {
}
