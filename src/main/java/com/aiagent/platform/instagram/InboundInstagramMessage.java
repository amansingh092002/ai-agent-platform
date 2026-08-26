package com.aiagent.platform.instagram;

/**
 * The app-level normalized shape every inbound Meta Instagram webhook message is converted into
 * immediately upon parsing -- nothing downstream of {@code InstagramWebhookService#parseMessages}
 * (in particular {@code InstagramChatService}, and transitively {@code AgentRuntime}) ever sees
 * Meta's own nested {@code entry[].messaging[]} JSON shape, mirroring {@code
 * InboundWhatsAppMessage}'s identical "do not leak provider-specific payload structures" rule.
 *
 * <p>{@code messageType} is {@code "text"} for a genuine text message; anything else (an image,
 * a story reply, a reaction, etc.) is marked unsupported for V1 -- see {@link #isText()} and the
 * README's "message types" section for what is deliberately not implemented yet.
 */
public record InboundInstagramMessage(
        String providerMessageId, String instagramBusinessAccountId, String externalUserId, String messageType, String text) {

    public boolean isText() {
        return "text".equals(messageType) && text != null;
    }
}
