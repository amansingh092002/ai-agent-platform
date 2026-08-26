package com.aiagent.platform.guardrail.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/** {@code piiAction}/{@code promptInjectionAction} are validated against the same small vocabulary the frontend presents -- see GuardrailController's mapping. Any field left {@code null} clears that override (reverts to the platform default). */
public record UpdateOrganizationGuardrailPolicyRequest(
        List<@Size(max = 200) String> blockedTopics,
        List<@Size(max = 200) String> escalationTopics,
        @Pattern(regexp = "ALLOW|REDACT|BLOCK_AND_RESPOND|ESCALATE") String piiAction,
        List<@Size(max = 200) String> forbiddenOutputPhrases,
        @Size(max = 500) String requiredDisclaimer,
        @Min(100) @Max(20000) Integer maxResponseLength,
        @Min(1) @Max(50) Integer maxEmailRecipients,
        List<@Size(max = 200) String> blockedEmailDomains,
        Boolean transferToHumanEnabled,
        Boolean businessHoursEnabled,
        @Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d") String businessHoursStart,
        @Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d") String businessHoursEnd,
        @Size(max = 60) String businessHoursTimezone,
        Boolean requireApprovalForAllTools,
        @Pattern(regexp = "ALLOW|ESCALATE|BLOCK_AND_RESPOND") String promptInjectionAction) {
}
