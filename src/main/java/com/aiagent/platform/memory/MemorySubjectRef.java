package com.aiagent.platform.memory;

/**
 * A channel-agnostic reference to "whose durable facts these are" -- the abstraction the phase's
 * spec asks for so a future WhatsApp/voice/API channel can plug in its own identity without
 * changing {@link AgentMemory}, {@link MemoryService}, or any tool that reads/writes memory.
 *
 * <p><strong>Trust boundary (do not weaken):</strong> a {@link MemorySubjectRef} must always be
 * built from a value the platform itself already resolved and trusts for this request -- for the
 * web widget today, that is {@code ToolExecutionContext.visitorId()} (itself sourced from {@code
 * Conversation.visitorId}, a server-generated token -- see that class's Javadoc). It must never
 * be built from a raw value a tool's LLM-generated arguments supplied, and never from an
 * arbitrary client-supplied "customer id" field -- see {@code SaveMemoryTool}/{@code
 * ForgetMemoryTool}, which build this exclusively from {@code ToolExecutionContext}.
 *
 * <p>{@code Conversation.visitorId} is honestly a per-browser, localStorage-durability identity,
 * not a globally reconciled "this is definitively the same human across devices/sessions"
 * identity -- a visitor who clears site data or switches devices gets a new one, and any memory
 * tied to the old one becomes unreachable (not deleted, just no longer looked up by this new
 * conversation). This is a real, documented limitation of the web-only V1, not something this
 * abstraction can fix on its own; a future authenticated or cross-channel identity would resolve
 * to the same {@link MemorySubjectType#AUTHENTICATED_USER}/phone-based subject across sessions.
 */
public record MemorySubjectRef(MemorySubjectType subjectType, String subjectId) {

    /** Visitor ids created for a WhatsApp conversation carry this prefix (see {@code WhatsAppChatService}) -- never anything a tool's arguments or message content could produce. */
    private static final String WHATSAPP_VISITOR_ID_PREFIX = "whatsapp:";

    /** Visitor ids created for a voice call carry this prefix (see {@code VoiceChatService}) -- derived only from the telephony provider's own verified caller number, never from spoken content the model transcribed. */
    private static final String VOICE_VISITOR_ID_PREFIX = "voice:";

    /** Visitor ids created for an Instagram conversation carry this prefix (see {@code InstagramChatService}) -- derived only from Meta's own verified sender IGSID, never from message text. */
    private static final String INSTAGRAM_VISITOR_ID_PREFIX = "instagram:";

    public static MemorySubjectRef webVisitor(String visitorId) {
        return new MemorySubjectRef(MemorySubjectType.WEB_VISITOR, visitorId);
    }

    /**
     * The one channel-aware construction path every tool/context-builder should use instead of
     * {@link #webVisitor} directly, now that {@code ToolExecutionContext#visitorId()} may carry a
     * web visitor's random token, a WhatsApp conversation's {@code "whatsapp:" + phone} identity,
     * or a voice call's {@code "voice:" + phone} identity (see {@code
     * Conversation#getVisitorId()}/{@code WhatsAppChatService}/{@code VoiceChatService}). Still
     * satisfies this class's trust-boundary requirement: {@code visitorId} itself is always the
     * platform-resolved value from {@code ToolExecutionContext}, never raw message content -- this
     * method only decides which {@link MemorySubjectType} that trusted value maps to.
     *
     * <p>Deliberately does NOT attempt to merge a voice caller's identity with a WhatsApp/web
     * identity that happens to share the same phone number or name -- see the phase's own
     * explicit "do not falsely merge identities just because names match" requirement. Each
     * channel's subject stays independent unless a future phase adds an explicit, verified
     * cross-channel linking step.
     */
    public static MemorySubjectRef fromVisitorId(String visitorId) {
        if (visitorId != null && visitorId.startsWith(WHATSAPP_VISITOR_ID_PREFIX)) {
            return new MemorySubjectRef(MemorySubjectType.WHATSAPP_PHONE, visitorId.substring(WHATSAPP_VISITOR_ID_PREFIX.length()));
        }
        if (visitorId != null && visitorId.startsWith(VOICE_VISITOR_ID_PREFIX)) {
            return new MemorySubjectRef(MemorySubjectType.VOICE_CALLER, visitorId.substring(VOICE_VISITOR_ID_PREFIX.length()));
        }
        if (visitorId != null && visitorId.startsWith(INSTAGRAM_VISITOR_ID_PREFIX)) {
            return new MemorySubjectRef(MemorySubjectType.INSTAGRAM_USER, visitorId.substring(INSTAGRAM_VISITOR_ID_PREFIX.length()));
        }
        return webVisitor(visitorId);
    }
}
