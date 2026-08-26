package com.aiagent.platform.tool;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.guardrail.GuardrailContext;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.PolicyDecision;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The shared "what happens to one {@link ToolCall}" decision -- extracted out of {@link
 * AgentRuntime} so the non-streaming tool-calling loop (here) and the Real-Time Voice V2/V3
 * streaming turn loop ({@code RealtimeAgentTurn}) resolve every tool call through the EXACT SAME
 * code, never two copies of "is this tool enabled / what does policy say / is the budget
 * exhausted" logic. This is the concrete mechanism behind this phase's "do not create a second
 * ToolExecutor" requirement: there is only ever one place a {@link ToolCall} is turned into either
 * an executed {@link ToolResult} or a paused {@link PendingApproval} signal, and both callers
 * (batch and streaming) go through it.
 *
 * <p>{@link #resolve} returning {@link Optional#empty()} means "this call requires human
 * approval" -- the caller must stop and pause, exactly as {@link AgentRuntime} already did before
 * this extraction.
 */
@Component
public class ToolCallResolver {

    private final ToolRegistry toolRegistry;
    private final ToolExecutor toolExecutor;
    private final ToolPolicyEngine toolPolicyEngine;
    private final AgentToolRepository agentToolRepository;
    private final GuardrailEngine guardrailEngine;
    private final int maxToolCallsPerRequest;
    private final int maxLoopIterations;

    public ToolCallResolver(
            ToolRegistry toolRegistry,
            ToolExecutor toolExecutor,
            ToolPolicyEngine toolPolicyEngine,
            AgentToolRepository agentToolRepository,
            GuardrailEngine guardrailEngine,
            @Value("${app.tools.max-tool-calls-per-request:5}") int maxToolCallsPerRequest,
            @Value("${app.tools.max-loop-iterations:5}") int maxLoopIterations) {
        this.toolRegistry = toolRegistry;
        this.toolExecutor = toolExecutor;
        this.toolPolicyEngine = toolPolicyEngine;
        this.agentToolRepository = agentToolRepository;
        this.guardrailEngine = guardrailEngine;
        this.maxToolCallsPerRequest = maxToolCallsPerRequest;
        this.maxLoopIterations = maxLoopIterations;
    }

    public int maxToolCallsPerRequest() {
        return maxToolCallsPerRequest;
    }

    public int maxLoopIterations() {
        return maxLoopIterations;
    }

    /** The model is offered exactly the tools THIS agent has enabled -- see {@link AgentRuntime}'s Javadoc. A tool enabled for the agent but since removed from {@link ToolRegistry} is silently excluded rather than offered as a broken definition. */
    public List<ToolDefinition> resolveAvailableTools(Agent agent) {
        return agentToolRepository.findByAgentIdAndEnabledTrue(agent.getId()).stream()
                .flatMap(agentTool -> toolRegistry.get(agentTool.getToolName()).stream())
                .map(Tool::definition)
                .toList();
    }

    public Set<String> toNameSet(List<ToolDefinition> tools) {
        return tools.stream().map(ToolDefinition::name).collect(Collectors.toSet());
    }

    public ToolExecutionContext buildContext(Agent agent, Conversation conversation) {
        return buildContext(agent, conversation, false);
    }

    /** {@code dryRun=true} for evaluation/replay executions only -- see {@link ToolExecutionContext}'s Javadoc. */
    public ToolExecutionContext buildContext(Agent agent, Conversation conversation, boolean dryRun) {
        return new ToolExecutionContext(
                agent.getOrganizationId(), agent.getId(), conversation.getId(), conversation.getVisitorId(),
                MDC.get(CorrelationIdFilter.MDC_KEY), dryRun);
    }

    /**
     * Empty means "this call requires human approval" -- the caller must stop and pause. Every
     * other outcome (not enabled, over budget, denied, or actually executed) is resolved
     * immediately and never needs a human.
     */
    public Optional<Resolution> resolve(ToolCall call, ToolExecutionContext context, Set<String> enabledToolNames, int toolCallsExecuted) {
        Optional<Tool> registeredTool = toolRegistry.get(call.toolName());

        // A tool that IS registered but was never enabled for this agent is rejected here, before
        // ToolExecutor or the policy engine ever sees it -- offering only enabled tools (see
        // resolveAvailableTools) is not enough on its own, since nothing stops a model (or a
        // forged response) from naming a real, globally-registered tool it was never offered.
        if (registeredTool.isPresent() && !enabledToolNames.contains(call.toolName())) {
            return Optional.of(new Resolution(
                    ToolResult.failure(call.id(), call.toolName(), "Tool not enabled for this agent: " + call.toolName()), false));
        }
        if (toolCallsExecuted >= maxToolCallsPerRequest) {
            return Optional.of(new Resolution(
                    ToolResult.failure(call.id(), call.toolName(), "Tool call limit exceeded for this request"), false));
        }
        // A genuinely unknown name (not registered anywhere) never reaches the policy engine --
        // there is nothing to approve/deny for a tool that doesn't exist. ToolExecutor itself
        // already reports "Unknown tool" safely.
        if (registeredTool.isEmpty()) {
            return Optional.of(new Resolution(toolExecutor.execute(call, context), true));
        }

        ToolExecutionPolicy basePolicy = toolPolicyEngine.decide(context.agentId(), call.toolName());
        PolicyDecision guardrailDecision = guardrailEngine.evaluateToolExecution(
                GuardrailContext.forTool(context.organizationId(), context.agentId(), context.conversationId(), context.dryRun(), call.toolName(), call.argumentsJson()));
        ToolExecutionPolicy policy = combineWithGuardrail(basePolicy, guardrailDecision);
        String guardrailReasonCode = policy != basePolicy || guardrailDecision.flagged() ? guardrailDecision.reasonCode() : null;

        return switch (policy) {
            case DENY -> Optional.of(new Resolution(
                    ToolResult.failure(call.id(), call.toolName(), "This action is not permitted by current policy"), false, guardrailReasonCode));
            case REQUIRE_APPROVAL -> Optional.empty();
            case AUTO_EXECUTE -> Optional.of(new Resolution(toolExecutor.execute(call, context), true, guardrailReasonCode));
        };
    }

    /**
     * Combines {@code ToolPolicyEngine}'s existing tool-level decision with the organization/
     * agent-level guardrail decision -- ALWAYS toward the stricter outcome, NEVER loosening the
     * tool's own policy (see {@link GuardrailEngine}'s Javadoc's precedence rule). A guardrail
     * {@code ESCALATE}/{@code BLOCK_AND_RESPOND} on a tool call has no direct {@code
     * ToolExecutionPolicy} equivalent -- both are treated as {@code DENY} for execution purposes
     * (the model still receives a safe failure result and may still produce a final answer).
     */
    private ToolExecutionPolicy combineWithGuardrail(ToolExecutionPolicy basePolicy, PolicyDecision guardrailDecision) {
        return switch (guardrailDecision.action()) {
            case DENY, ESCALATE, BLOCK_AND_RESPOND -> ToolExecutionPolicy.DENY;
            case REQUIRE_APPROVAL -> basePolicy == ToolExecutionPolicy.DENY ? ToolExecutionPolicy.DENY : ToolExecutionPolicy.REQUIRE_APPROVAL;
            case ALLOW, REDACT -> basePolicy;
        };
    }

    /** {@code guardrailReasonCode} is non-null only when a guardrail decision actually changed (or flagged) the outcome -- see {@link AgentRuntime#processToolCalls}, which surfaces it as a separate {@code GUARDRAIL} trace step. */
    public record Resolution(ToolResult result, boolean consumedBudget, String guardrailReasonCode) {

        public Resolution(ToolResult result, boolean consumedBudget) {
            this(result, consumedBudget, null);
        }
    }
}
