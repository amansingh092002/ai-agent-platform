package com.aiagent.platform.llm;

/**
 * The role of a single turn in a conversation passed to an {@link LlmProvider}. The system
 * prompt is conveyed separately, not as a message. {@code TOOL} represents a tool execution
 * result being reported back to the model -- see {@link LlmMessage#toolResult}; it is never
 * used for a real end-user turn and is never persisted as a {@code ConversationMessage}.
 */
public enum LlmMessageRole {
    USER,
    ASSISTANT,
    TOOL
}
