package com.aiagent.platform.memory;

/**
 * Which kind of identity {@link MemorySubjectRef#subjectId()} is. Only {@link #WEB_VISITOR} is
 * ever actually produced in this phase (from {@code Conversation#getVisitorId()}) -- the other
 * values exist so the schema and every piece of code that handles a {@link MemorySubjectRef}
 * (storage, retrieval, deletion) is already correct for a future channel without a migration or
 * a data model change; see {@link MemorySubjectRef}'s Javadoc for why none of those channels are
 * implemented now.
 */
public enum MemorySubjectType {
    /** {@code Conversation.visitorId} -- a server-generated opaque token, not a globally reconciled cross-device customer identity (see {@link MemorySubjectRef}'s Javadoc). */
    WEB_VISITOR,
    /** A platform user id -- for a future authenticated-chat surface (e.g. a logged-in customer portal). Not implemented in this phase. */
    AUTHENTICATED_USER,
    /** A WhatsApp phone number -- see {@code WhatsAppChatService}. */
    WHATSAPP_PHONE,
    /** A voice-call caller id, derived from the telephony provider's own verified caller number -- see {@code VoiceChatService}. */
    VOICE_CALLER,
    /** An Instagram-scoped user id (the sender's IGSID from Meta's webhook payload) -- see {@code InstagramChatService}. Never linked to a WhatsApp/web/voice identity automatically, even if a later message reveals a matching phone/name (see {@code MemorySubjectRef}'s "do not falsely merge" rule). */
    INSTAGRAM_USER,
    /** A machine/API client identity (e.g. an API key's owning integration). Not implemented in this phase. */
    API_CLIENT
}
