package com.aiagent.platform.guardrail.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record UpdateAgentGuardrailPolicyRequest(
        List<@Size(max = 200) String> blockedTopics,
        List<@Size(max = 200) String> escalationTopics,
        @Pattern(regexp = "ALLOW|REDACT|BLOCK_AND_RESPOND|ESCALATE") String piiAction,
        @Min(100) @Max(20000) Integer maxResponseLength,
        Boolean requireApprovalForAllTools,
        Boolean transferToHumanEnabled) {
}
