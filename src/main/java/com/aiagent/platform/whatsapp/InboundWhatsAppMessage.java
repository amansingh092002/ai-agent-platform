package com.aiagent.platform.whatsapp;

/**
 * The app-level normalized shape every inbound Meta webhook message is converted into
 * immediately upon parsing -- nothing downstream of {@code WhatsAppWebhookService#parseMessages}
 * (in particular {@code WhatsAppChatService}, and transitively {@code AgentRuntime}) ever sees
 * Meta's own nested {@code entry[].changes[].value.messages[]} JSON shape, per the phase's
 * explicit "do not leak Meta-specific payload structures" requirement.
 */
public record InboundWhatsAppMessage(
        String providerMessageId, String phoneNumberId, String fromPhone, String messageType, String text) {

    public boolean isText() {
        return "text".equals(messageType) && text != null;
    }
}
