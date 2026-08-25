package com.aiagent.platform.whatsapp;

/** Mirrors {@code CalendarConnectionStatus}/{@code CrmConnectionStatus} exactly -- see their Javadoc for the full reasoning (NOT_CONNECTED is never persisted; ERROR must never silently degrade to "drop the message" the way NOT_CONNECTED/DISCONNECTED honestly do at the routing layer). */
public enum WhatsAppConnectionStatus {
    NOT_CONNECTED,
    CONNECTED,
    ERROR,
    DISCONNECTED
}
