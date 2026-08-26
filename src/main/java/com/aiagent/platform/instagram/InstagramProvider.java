package com.aiagent.platform.instagram;

/**
 * Provider-neutral outbound Instagram messaging -- {@code AgentRuntime} and every tool remain
 * entirely unaware this interface (or Meta) exists at all; only {@code InstagramChatService} and
 * {@code InstagramOutboundDispatcher} depend on it. Mirrors {@code WhatsAppProvider}'s identical
 * role.
 *
 * <p>Implementations must never throw -- every outcome (including a failure to reach Meta) is
 * returned as an {@link InstagramSendResult}, matching {@code WhatsAppProvider}'s "never throws"
 * rule so callers can always safely best-effort deliver a message without needing their own
 * try/catch.
 */
public interface InstagramProvider {

    InstagramSendResult sendTextMessage(OrganizationInstagramConnection connection, String recipientId, String text);
}
