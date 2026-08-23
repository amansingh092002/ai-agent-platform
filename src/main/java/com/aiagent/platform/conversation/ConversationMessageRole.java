package com.aiagent.platform.conversation;

/** Role of a persisted {@link ConversationMessage}. SYSTEM exists structurally but this phase never persists one -- the system prompt lives on {@code Agent} and is never duplicated into stored messages. */
public enum ConversationMessageRole {
    SYSTEM,
    USER,
    ASSISTANT
}
