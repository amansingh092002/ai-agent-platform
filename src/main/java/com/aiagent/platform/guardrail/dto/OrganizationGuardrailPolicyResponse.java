package com.aiagent.platform.guardrail.dto;

import java.util.List;

/** {@code null} fields mean "not configured -- platform default applies" (see GuardrailPolicyResolver). */
public record OrganizationGuardrailPolicyResponse(
        List<String> blockedTopics,
        List<String> escalationTopics,
        String piiAction,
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
        String promptInjectionAction) {
}
