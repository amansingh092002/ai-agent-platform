package com.aiagent.platform.tool;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The single, authoritative source of "may this tool call actually run right now" -- the LLM
 * never decides this; it only ever sees the resulting {@link ToolResult} (a denial, or the real
 * outcome). Resolution order: an explicit per-agent {@link AgentTool#getPolicy()} override wins
 * if set; otherwise a safe, risk-based default applies (see {@link #defaultPolicyFor}). A tool
 * with no configuration at all still gets a safe default -- missing configuration must never
 * silently make a {@code HIGH_RISK} action auto-execute.
 *
 * <p>Organization-wide policy overrides are a documented future extension point (see the phase's
 * "organization policy where applicable" requirement) -- not implemented in this phase since
 * nothing yet needs it; {@link #decide} is the one place a future org-level rule would be
 * consulted, ahead of the agent-specific override or folded into the same precedence chain.
 */
@Component
public class ToolPolicyEngine {

    private final ToolRegistry toolRegistry;
    private final AgentToolRepository agentToolRepository;

    public ToolPolicyEngine(ToolRegistry toolRegistry, AgentToolRepository agentToolRepository) {
        this.toolRegistry = toolRegistry;
        this.agentToolRepository = agentToolRepository;
    }

    /** Callers must have already verified the tool is registered and enabled for this agent -- this method still degrades safely (to the strictest policy) if that invariant is ever violated. */
    public ToolExecutionPolicy decide(UUID agentId, String toolName) {
        ToolExecutionPolicy explicitOverride = agentToolRepository.findByAgentIdAndToolName(agentId, toolName)
                .map(AgentTool::getPolicy)
                .orElse(null);
        if (explicitOverride != null) {
            return explicitOverride;
        }

        return toolRegistry.get(toolName)
                .map(tool -> defaultPolicyFor(tool.metadata().riskLevel()))
                .orElse(ToolExecutionPolicy.REQUIRE_APPROVAL);
    }

    private ToolExecutionPolicy defaultPolicyFor(ToolRiskLevel riskLevel) {
        return switch (riskLevel) {
            case READ_ONLY, LOW_RISK -> ToolExecutionPolicy.AUTO_EXECUTE;
            case HIGH_RISK -> ToolExecutionPolicy.REQUIRE_APPROVAL;
        };
    }
}
