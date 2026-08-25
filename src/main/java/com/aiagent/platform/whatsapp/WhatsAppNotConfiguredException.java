package com.aiagent.platform.whatsapp;

/** Never at application startup -- {@code META_WHATSAPP_APP_ID}/{@code META_WHATSAPP_APP_SECRET}/etc are read lazily, only when a WhatsApp operation is actually attempted (mirrors {@code GoogleCalendarNotConfiguredException}/{@code CrmNotConfiguredException}). */
public class WhatsAppNotConfiguredException extends RuntimeException {
    public WhatsAppNotConfiguredException(String message) {
        super(message);
    }
}
