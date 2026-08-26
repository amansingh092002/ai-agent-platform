package com.aiagent.platform.guardrail.dto;

import java.util.List;

public record AgentGuardrailPolicyResponse(
        List<String> blockedTopics,
        List<String> escalationTopics,
        String piiAction,
        Integer maxResponseLength,
        Boolean requireApprovalForAllTools,
        Boolean transferToHumanEnabled) {
}
