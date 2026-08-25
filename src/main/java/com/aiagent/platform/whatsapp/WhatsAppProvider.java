package com.aiagent.platform.whatsapp;

/**
 * Provider-neutral outbound WhatsApp messaging -- {@code AgentRuntime} and every tool remain
 * entirely unaware this interface (or Meta) exists at all; only {@code WhatsAppChatService} and
 * {@code WhatsAppOutboundDispatcher} depend on it. A future non-Meta BSP would implement this
 * same interface with zero change anywhere else (mirrors {@code CrmProvider}'s identical role).
 *
 * <p>Implementations must never throw -- every outcome (including a failure to reach Meta) is
 * returned as a {@link WhatsAppSendResult}, matching {@code CrmProvider}'s "never throws" rule
 * so callers can always safely best-effort deliver a message without needing their own try/catch.
 */
public interface WhatsAppProvider {

    WhatsAppSendResult sendTextMessage(OrganizationWhatsAppConnection connection, String toPhone, String text);

    void markMessageRead(OrganizationWhatsAppConnection connection, String providerMessageId);
}
