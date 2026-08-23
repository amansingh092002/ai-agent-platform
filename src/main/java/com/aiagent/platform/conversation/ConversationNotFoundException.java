package com.aiagent.platform.conversation;

/** Thrown when a conversationId doesn't exist, or exists but doesn't belong to the requested agent/organization -- indistinguishable, by design (never reveal whether another tenant's conversation exists). */
public class ConversationNotFoundException extends RuntimeException {

    public ConversationNotFoundException() {
        super("Conversation not found");
    }
}
