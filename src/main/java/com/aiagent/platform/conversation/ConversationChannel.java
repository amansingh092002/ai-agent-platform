package com.aiagent.platform.conversation;

/**
 * Which channel a conversation is happening over. {@code WEB} (the default -- see {@link
 * Conversation#channel}) covers both the direct public chat endpoint and the embeddable widget,
 * neither of which distinguished themselves before this phase; {@link #WHATSAPP} is the first
 * channel to actually need that distinction, since it requires its own stable, phone-derived
 * {@code visitorId} lookup (see {@code ConversationRepository#findFirstByAgentIdAndChannelAndVisitorIdOrderByCreatedAtDesc})
 * and its own memory-subject type (see {@code MemorySubjectRef#fromVisitorId}). Adding a future
 * channel (voice, an authenticated API client) means adding one more value here, never a second
 * conversation table.
 */
public enum ConversationChannel {
    WEB,
    WHATSAPP,
    VOICE
}
