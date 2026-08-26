package com.aiagent.platform.instagram;

/** Mirrors {@code WhatsAppConnectionStatus}/{@code CalendarConnectionStatus} exactly -- see their Javadoc for the full reasoning (NOT_CONNECTED is never persisted; ERROR must never silently degrade to "drop the message" the way NOT_CONNECTED/DISCONNECTED honestly do at the routing layer). */
public enum InstagramConnectionStatus {
    NOT_CONNECTED,
    CONNECTED,
    ERROR,
    DISCONNECTED
}
