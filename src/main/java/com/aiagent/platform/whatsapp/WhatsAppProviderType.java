package com.aiagent.platform.whatsapp;

/** Which WhatsApp provider a connection is for. Only {@link #META} (WhatsApp Cloud API) exists in this phase -- the column/enum exists so a future BSP provider does not require a schema change, mirroring {@code CalendarProvider}/{@code CrmProviderType}. */
public enum WhatsAppProviderType {
    META
}
