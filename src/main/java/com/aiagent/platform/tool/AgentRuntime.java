package com.aiagent.platform.tool;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.knowledge.AgentKnowledgeBaseRepository;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmUsageGuard;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.llm.ToolResult;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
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
 * <p><strong>v1 tool-enablement policy (see {@link #resolveAvailableTools}):</strong> an agent is
 * offered every registered tool if it has at least one attached knowledge base, and none
 * otherwise -- deliberately reuses the existing {@code AgentKnowledgeBase} attachment as the
 * enablement signal instead of introducing a new schema/flag, since the only tool that exists
 * right now ({@code KnowledgeSearchTool}) is meaningless without one. This is a documented v1
 * simplification: a future phase adding a second, knowledge-independent tool should replace this
 * with a real per-tool, per-agent enablement mechanism rather than extending this rule.
 */
@Service
public class AgentRuntime {

    private final LlmUsageGuard llmUsageGuard;
    private final ToolRegistry toolRegistry;
    private final ToolExecutor toolExecutor;
    private final AgentKnowledgeBaseRepository agentKnowledgeBaseRepository;
    private final int maxLoopIterations;
    private final int maxToolCallsPerRequest;

    public AgentRuntime(
            LlmUsageGuard llmUsageGuard,
            ToolRegistry toolRegistry,
            ToolExecutor toolExecutor,
            AgentKnowledgeBaseRepository agentKnowledgeBaseRepository,
            @Value("${app.tools.max-loop-iterations:5}") int maxLoopIterations,
            @Value("${app.tools.max-tool-calls-per-request:5}") int maxToolCallsPerRequest) {
        this.llmUsageGuard = llmUsageGuard;
        this.toolRegistry = toolRegistry;
        this.toolExecutor = toolExecutor;
        this.agentKnowledgeBaseRepository = agentKnowledgeBaseRepository;
        this.maxLoopIterations = maxLoopIterations;
        this.maxToolCallsPerRequest = maxToolCallsPerRequest;
    }

    public LlmCompletionResponse execute(Agent agent, Conversation conversation, List<LlmMessage> messages, String knowledgeContext) {
        List<ToolDefinition> availableTools = resolveAvailableTools(agent);
        List<LlmMessage> workingMessages = new ArrayList<>(messages);
        ToolExecutionContext context = new ToolExecutionContext(
                agent.getOrganizationId(),
                agent.getId(),
                conversation.getId(),
                conversation.getVisitorId(),
                MDC.get(CorrelationIdFilter.MDC_KEY));

        int toolCallsExecuted = 0;
        for (int iteration = 0; iteration < maxLoopIterations; iteration++) {
            List<ToolDefinition> toolsForThisCall = toolCallsExecuted < maxToolCallsPerRequest ? availableTools : List.of();
            LlmCompletionResponse response = llmUsageGuard.executeCompletion(
                    agent.getOrganizationId(), agent.getId(), workingMessages, knowledgeContext, toolsForThisCall);

            if (!response.hasToolCalls()) {
                return response;
            }

            workingMessages.add(LlmMessage.assistantToolCalls(response.toolCalls()));
            for (ToolCall call : response.toolCalls()) {
                ToolResult result;
                if (toolCallsExecuted >= maxToolCallsPerRequest) {
                    result = ToolResult.failure(call.id(), call.toolName(), "Tool call limit exceeded for this request");
                } else {
                    result = toolExecutor.execute(call, context);
                    toolCallsExecuted++;
                }
                workingMessages.add(LlmMessage.toolResult(result));
            }
        }

        throw new AgentToolLoopLimitExceededException();
    }

    private List<ToolDefinition> resolveAvailableTools(Agent agent) {
        if (agentKnowledgeBaseRepository.findByAgentId(agent.getId()).isEmpty()) {
            return List.of();
        }
        return toolRegistry.list();
    }
}
