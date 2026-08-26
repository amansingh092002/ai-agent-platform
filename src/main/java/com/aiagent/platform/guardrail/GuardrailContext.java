package com.aiagent.platform.guardrail;

import com.aiagent.platform.conversation.ConversationChannel;
import java.util.UUID;

/**
 * Everything one {@link GuardrailEngine} check needs, built exclusively from values the caller
 * already trusts (the same "never derive scope from user/model input" rule every {@code Tool}
 * already follows -- see {@code ToolExecutionContext}'s Javadoc). {@code userInput}/{@code
 * responseText}/{@code toolName}/{@code toolArgumentsJson} are populated only for the checks
 * that use them -- {@code null} elsewhere.
 */
public record GuardrailContext(
        UUID organizationId,
        UUID agentId,
        ConversationChannel channel,
        UUID conversationId,
        boolean dryRun,
        String userInput,
        String responseText,
        String toolName,
        String toolArgumentsJson) {

    public static GuardrailContext forInput(UUID organizationId, UUID agentId, ConversationChannel channel, UUID conversationId, boolean dryRun, String userInput) {
        return new GuardrailContext(organizationId, agentId, channel, conversationId, dryRun, userInput, null, null, null);
    }

    public static GuardrailContext forOutput(UUID organizationId, UUID agentId, ConversationChannel channel, UUID conversationId, boolean dryRun, String responseText) {
        return new GuardrailContext(organizationId, agentId, channel, conversationId, dryRun, null, responseText, null, null);
    }

    /** Channel is deliberately not required here -- {@link GuardrailEngine#evaluateToolExecution} has no per-channel behavior in this phase (tool/action rules are the same regardless of which channel triggered them). */
    public static GuardrailContext forTool(UUID organizationId, UUID agentId, UUID conversationId, boolean dryRun, String toolName, String toolArgumentsJson) {
        return new GuardrailContext(organizationId, agentId, null, conversationId, dryRun, null, null, toolName, toolArgumentsJson);
    }
}
