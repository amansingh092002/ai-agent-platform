package com.aiagent.platform.tool;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import com.aiagent.platform.router.ModelRouteDecision;
import com.aiagent.platform.router.ModelRouteOverride;
import com.aiagent.platform.router.ModelRouter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The tool-calling loop -- {@code ChatService}'s single call to {@code
 * LlmUsageGuard.executeCompletion(...)} becomes, from {@code ChatService}'s point of view, a
 * single call to {@link #execute} here instead; everything else about the existing pipeline
 * (RAG context computed once up front, persistence, quota, rate limiting) is unchanged. Internally,
 * this may call {@code LlmUsageGuard.executeCompletion(...)} MULTIPLE times -- once per
 * round-trip of the loop -- each one a completely ordinary, independently
 * reserved/finalized/quota-checked call, exactly like any other. There is no second LLM pipeline
 * here: this class is purely an orchestration layer in front of the same {@link LlmUsageGuard}
 * every non-tool-calling request already went through.
 *
 * <p><strong>Hard limits (never an infinite loop):</strong> {@code app.tools.max-loop-iterations}
 * bounds LLM round-trips; {@code app.tools.max-tool-calls-per-request} bounds actual tool
 * executions across the whole request. Once the tool-call budget is exhausted, any further
 * tool call the model requests in the same turn is answered with an immediate "limit exceeded"
 * {@link ToolResult} (never executed) so the model still gets a turn to react and produce a
 * final answer; if the iteration budget is exhausted first, {@link
 * AgentToolLoopLimitExceededException} is thrown (mapped to a safe 502 by {@code
 * GlobalExceptionHandler}) rather than ever returning a half-finished or fabricated answer.
 *
 * <p><strong>Per-agent tool enablement (see {@link ToolCallResolver#resolveAvailableTools}):</strong>
 * the model is offered exactly the tools this specific agent has enabled -- see {@code
 * AgentTool}/{@code AgentToolService} -- never every registered tool. A tool that is enabled but
 * has since been removed from the {@link ToolRegistry} is silently excluded rather than offered
 * as a broken definition.
 *
 * <p><strong>Human-in-the-loop (Phase E):</strong> every tool call this loop is about to run
 * first goes through {@link ToolCallResolver#resolve} (which itself consults {@link
 * ToolPolicyEngine#decide}) -- {@code DENY} becomes a safe failure result (the model may still
 * finalize a response); {@code REQUIRE_APPROVAL} PAUSES the loop immediately (see {@link
 * #processToolCalls}) and returns a {@link PendingApproval} instead of ever calling {@link
 * ToolExecutor}. This class has zero knowledge of the {@code approval} package or how a paused
 * round is persisted/resumed -- {@link PendingApproval} is plain data; {@code ApprovalService}
 * (which DOES depend on this class, to call {@link #resume}) is what turns it into a durable
 * {@code ApprovalRequest} and later replays it. Never holds a database transaction or HTTP
 * request open waiting for a human -- pausing is just returning.
 *
 * <p><strong>Real-Time Voice V3:</strong> {@link ToolCallResolver} (tool resolution/policy/
 * execution) is a SEPARATE, shared bean specifically so {@code RealtimeAgentTurn} (the streaming
 * counterpart of this loop, used only by realtime voice) can resolve every tool call through the
 * exact same code as this class -- never a second tool-execution/policy implementation.
 */
@Service
public class AgentRuntime {

    private final LlmUsageGuard llmUsageGuard;
    private final ToolCallResolver toolCallResolver;
    private final ModelRouter modelRouter;

    public AgentRuntime(LlmUsageGuard llmUsageGuard, ToolCallResolver toolCallResolver, ModelRouter modelRouter) {
        this.llmUsageGuard = llmUsageGuard;
        this.toolCallResolver = toolCallResolver;
        this.modelRouter = modelRouter;
    }

    public AgentRuntimeResult execute(
            Agent agent, Conversation conversation, List<LlmMessage> messages, String memoryContext, String knowledgeContext) {
        return execute(agent, conversation, messages, memoryContext, knowledgeContext, false);
    }

    /** {@code dryRun=true} routes every tool call in this turn through a {@link ToolExecutionContext} that costly/external tools must honor -- see its Javadoc. Used only by Phase L's evaluation runner and trace replay; every real customer channel keeps calling the 5-arg overload above. */
    public AgentRuntimeResult execute(
            Agent agent, Conversation conversation, List<LlmMessage> messages, String memoryContext, String knowledgeContext, boolean dryRun) {
        List<ToolDefinition> availableTools = toolCallResolver.resolveAvailableTools(agent);
        Set<String> enabledToolNames = toolCallResolver.toNameSet(availableTools);
        ToolExecutionContext context = toolCallResolver.buildContext(agent, conversation, dryRun);
        return loop(agent, conversation.getChannel(), context, new ArrayList<>(messages), memoryContext, knowledgeContext, availableTools,
                enabledToolNames, List.of(), 0, 0, new ArrayList<>());
    }

    /**
     * Resumes a previously paused round after a human approval decision. {@code resolvedResult}
     * is the outcome of the tool call that was pending (its real {@link ToolExecutor} result if
     * approved, or a safe denial/rejection {@link ToolResult} otherwise). {@code remainingCalls}
     * are sibling tool calls from the same original LLM response not yet processed when the loop
     * paused -- each is re-evaluated fresh through {@link ToolPolicyEngine}, exactly like any
     * other tool call (policy may have changed since the approval was created).
     *
     * <p>{@code agent}/{@code conversation} must already be freshly re-resolved by the caller
     * (see {@code ApprovalService#approve}'s revalidation sequence) -- nothing here trusts
     * anything from the original paused request beyond the plain data explicitly passed in.
     */
    public AgentRuntimeResult resume(
            Agent agent,
            Conversation conversation,
            List<LlmMessage> workingMessages,
            String memoryContext,
            String knowledgeContext,
            ToolResult resolvedResult,
            List<ToolCall> remainingCalls,
            int toolCallsExecutedSoFar,
            int loopIterationSoFar) {
        List<ToolDefinition> availableTools = toolCallResolver.resolveAvailableTools(agent);
        Set<String> enabledToolNames = toolCallResolver.toNameSet(availableTools);
        ToolExecutionContext context = toolCallResolver.buildContext(agent, conversation);

        workingMessages.add(LlmMessage.toolResult(resolvedResult));
        return loop(agent, conversation.getChannel(), context, workingMessages, memoryContext, knowledgeContext, availableTools, enabledToolNames,
                remainingCalls, toolCallsExecutedSoFar, loopIterationSoFar, new ArrayList<>());
    }

    /**
     * The shared loop body for both a fresh {@link #execute} and a {@link #resume} -- never
     * duplicated between the two entry points. Processes any already-pending tool calls first
     * (only non-empty when resuming), then continues the normal LLM-round-trip loop starting at
     * {@code startIteration}.
     */
    private AgentRuntimeResult loop(
            Agent agent,
            ConversationChannel channel,
            ToolExecutionContext context,
            List<LlmMessage> workingMessages,
            String memoryContext,
            String knowledgeContext,
            List<ToolDefinition> availableTools,
            Set<String> enabledToolNames,
            List<ToolCall> pendingCalls,
            int toolCallsExecutedAtStart,
            int startIteration,
            List<TraceStepRecord> steps) {
        int toolCallsExecuted = toolCallsExecutedAtStart;

        if (!pendingCalls.isEmpty()) {
            ProcessOutcome outcome = processToolCalls(
                    context, enabledToolNames, pendingCalls, workingMessages, memoryContext, knowledgeContext, toolCallsExecuted, startIteration, steps);
            if (outcome.pendingApproval() != null) {
                return AgentRuntimeResult.pendingApproval(outcome.pendingApproval(), steps);
            }
            toolCallsExecuted = outcome.toolCallsExecuted();
        }

        for (int iteration = startIteration; iteration < toolCallResolver.maxLoopIterations(); iteration++) {
            List<ToolDefinition> toolsForThisCall = toolCallsExecuted < toolCallResolver.maxToolCallsPerRequest() ? availableTools : List.of();
            boolean hasRagContext = knowledgeContext != null && !knowledgeContext.isBlank();
            boolean hasMemoryContext = memoryContext != null && !memoryContext.isBlank();
            int approxPromptTokens = estimatePromptTokens(workingMessages, memoryContext, knowledgeContext);
            ModelRouteDecision decision = modelRouter.route(
                    agent, channel, !toolsForThisCall.isEmpty(), hasRagContext, hasMemoryContext, approxPromptTokens, iteration, toolCallsExecuted, false);

            LlmCompletionResponse response = executeLlmRoundWithFallback(
                    context, workingMessages, memoryContext, knowledgeContext, toolsForThisCall, decision, steps);

            if (!response.hasToolCalls()) {
                return AgentRuntimeResult.completed(response, steps);
            }

            workingMessages.add(LlmMessage.assistantToolCalls(response.toolCalls()));
            ProcessOutcome outcome = processToolCalls(
                    context, enabledToolNames, response.toolCalls(), workingMessages, memoryContext, knowledgeContext, toolCallsExecuted, iteration + 1, steps);
            if (outcome.pendingApproval() != null) {
                return AgentRuntimeResult.pendingApproval(outcome.pendingApproval(), steps);
            }
            toolCallsExecuted = outcome.toolCallsExecuted();
        }

        throw new AgentToolLoopLimitExceededException();
    }

    /**
     * Calls {@code LlmUsageGuard} through {@code ModelRouter}'s chosen candidate; on a genuine
     * provider failure (never a normal "no answer"), retries ONCE with {@code decision}'s first
     * {@link ModelRouteDecision#fallbackCandidates()} entry, if any -- see the class Javadoc's
     * hard safety boundary and the phase's own "for a failed LLM round before tool execution, safe
     * fallback may be allowed" rule. This is always safe regardless of how many tool calls already
     * executed in EARLIER rounds of this same turn: retrying the LLM call itself never repeats a
     * tool's side effect, since a round's own tool calls only ever execute AFTER that round's LLM
     * response already succeeded -- a failed round, by definition, has none to repeat. If the
     * fallback ALSO fails, the ORIGINAL exception is rethrown (never the fallback's), preserving
     * the exact exception type every existing caller already handles.
     */
    private LlmCompletionResponse executeLlmRoundWithFallback(
            ToolExecutionContext context,
            List<LlmMessage> workingMessages,
            String memoryContext,
            String knowledgeContext,
            List<ToolDefinition> toolsForThisCall,
            ModelRouteDecision decision,
            List<TraceStepRecord> steps) {
        long startNanos = System.nanoTime();
        try {
            LlmCompletionResponse response = llmUsageGuard.executeCompletion(
                    context.organizationId(), context.agentId(), workingMessages, memoryContext, knowledgeContext, toolsForThisCall,
                    ModelRouteOverride.from(decision));
            steps.add(TraceStepRecord.llmCall(
                    true, elapsedMillis(startNanos), response.provider(), response.model(), response.inputTokens(), response.outputTokens(), null,
                    decision.tier().name(), decision.reasonCode()));
            return response;
        } catch (RuntimeException ex) {
            steps.add(TraceStepRecord.llmCall(
                    false, elapsedMillis(startNanos), decision.provider(), decision.model(), 0, 0, safeErrorMessage(ex), decision.tier().name(),
                    decision.reasonCode()));
            if (decision.fallbackCandidates().isEmpty()) {
                throw ex;
            }
            ModelRouteDecision.Candidate fallback = decision.fallbackCandidates().get(0);
            long fallbackStartNanos = System.nanoTime();
            try {
                LlmCompletionResponse response = llmUsageGuard.executeCompletion(
                        context.organizationId(), context.agentId(), workingMessages, memoryContext, knowledgeContext, toolsForThisCall,
                        new ModelRouteOverride(fallback.provider(), fallback.model()));
                steps.add(TraceStepRecord.llmCall(
                        true, elapsedMillis(fallbackStartNanos), response.provider(), response.model(), response.inputTokens(),
                        response.outputTokens(), null, decision.tier().name(), "FALLBACK_USED"));
                return response;
            } catch (RuntimeException fallbackEx) {
                steps.add(TraceStepRecord.llmCall(
                        false, elapsedMillis(fallbackStartNanos), fallback.provider(), fallback.model(), 0, 0, safeErrorMessage(fallbackEx),
                        decision.tier().name(), "FALLBACK_ALSO_FAILED"));
                throw ex;
            }
        }
    }

    /** A deterministic, in-memory approximation (no network call, no LLM classifier -- see the phase's own explicit requirement) -- roughly 4 characters per token, a common rough heuristic. Never claims exactness; used only to pick a context-window-compatible model and to estimate cost, both of which already tolerate approximation (see {@code ModelRoutingPolicy}). */
    private int estimatePromptTokens(List<LlmMessage> workingMessages, String memoryContext, String knowledgeContext) {
        int chars = 0;
        for (LlmMessage message : workingMessages) {
            chars += message.content() == null ? 0 : message.content().length();
        }
        chars += memoryContext == null ? 0 : memoryContext.length();
        chars += knowledgeContext == null ? 0 : knowledgeContext.length();
        return chars / 4;
    }

    private long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /** Never a raw exception message/stack trace in a trace step -- mirrors {@code ToolExecutor}'s own safe-error-message convention. */
    private String safeErrorMessage(RuntimeException ex) {
        return ex.getClass().getSimpleName();
    }

    /**
     * Processes {@code calls} in order, appending a {@link ToolResult} message for each -- until
     * either all are handled, or one requires human approval, in which case processing stops
     * IMMEDIATELY (nothing after it in {@code calls} is touched) and the remainder is carried
     * forward in the returned {@link PendingApproval} for {@link #resume} to pick back up later.
     */
    private ProcessOutcome processToolCalls(
            ToolExecutionContext context,
            Set<String> enabledToolNames,
            List<ToolCall> calls,
            List<LlmMessage> workingMessages,
            String memoryContext,
            String knowledgeContext,
            int toolCallsExecutedAtStart,
            int nextIteration,
            List<TraceStepRecord> steps) {
        int toolCallsExecuted = toolCallsExecutedAtStart;

        for (int i = 0; i < calls.size(); i++) {
            ToolCall call = calls.get(i);
            long startNanos = System.nanoTime();
            Optional<ToolCallResolver.Resolution> resolution = toolCallResolver.resolve(call, context, enabledToolNames, toolCallsExecuted);
            if (resolution.isEmpty()) {
                List<ToolCall> remaining = List.copyOf(calls.subList(i + 1, calls.size()));
                PendingApproval pending = new PendingApproval(
                        context.organizationId(),
                        context.agentId(),
                        context.conversationId(),
                        call,
                        remaining,
                        List.copyOf(workingMessages),
                        memoryContext,
                        knowledgeContext,
                        toolCallsExecuted,
                        nextIteration);
                return new ProcessOutcome(toolCallsExecuted, pending);
            }

            if (resolution.get().consumedBudget()) {
                toolCallsExecuted++;
            }
            ToolResult result = resolution.get().result();
            if (resolution.get().guardrailReasonCode() != null) {
                steps.add(TraceStepRecord.guardrail(resolution.get().guardrailReasonCode(), result.success(), result.errorMessage()));
            }
            steps.add(TraceStepRecord.toolCall(
                    result.toolName(), result.success(), elapsedMillis(startNanos), truncate(call.argumentsJson()),
                    truncate(result.resultJson()), result.errorMessage()));
            workingMessages.add(LlmMessage.toolResult(result));
        }
        return new ProcessOutcome(toolCallsExecuted, null);
    }

    private static final int MAX_STEP_SUMMARY_LENGTH = 500;

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > MAX_STEP_SUMMARY_LENGTH ? value.substring(0, MAX_STEP_SUMMARY_LENGTH) + "..." : value;
    }

    private record ProcessOutcome(int toolCallsExecuted, PendingApproval pendingApproval) {
    }
}
