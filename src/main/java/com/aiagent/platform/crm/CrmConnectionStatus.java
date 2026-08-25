package com.aiagent.platform.crm;

/** Mirrors {@code CalendarConnectionStatus} exactly -- see its Javadoc for the full reasoning (NOT_CONNECTED is never persisted; ERROR must never silently degrade to "skip sync" the way NOT_CONNECTED/DISCONNECTED honestly do). */
public enum CrmConnectionStatus {
    NOT_CONNECTED,
    CONNECTED,
    ERROR,
    DISCONNECTED
}
