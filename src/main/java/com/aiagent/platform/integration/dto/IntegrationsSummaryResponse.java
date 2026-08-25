package com.aiagent.platform.integration.dto;

/** One call for the dashboard's Integrations page to render an overview of every integration at once -- each integration's own detailed management endpoints (connect/disconnect/select-calendar/etc.) are unchanged and still live under their own existing paths. Never carries a credential. */
public record IntegrationsSummaryResponse(
        String calendarStatus, String crmStatus, String crmProvider, boolean emailConfigured, String whatsappStatus, String voiceStatus) {
}
