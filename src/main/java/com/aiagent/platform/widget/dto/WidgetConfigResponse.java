package com.aiagent.platform.widget.dto;

import com.aiagent.platform.widget.WidgetLauncherPosition;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Admin (organization-scoped, authenticated) view of a widget's full configuration. {@code
 * configured} is {@code false} when the agent has no {@link com.aiagent.platform.widget.WidgetConfig}
 * row yet -- matching {@code QuotaResponse}'s identical "not configured yet" convention -- in
 * which case every field below {@code enabled} still carries the same default values a newly
 * created widget would have, so the dashboard can prefill a creation form with them; {@code
 * publicId}, {@code embedSnippet}, {@code createdAt}, and {@code updatedAt} are {@code null} in
 * that state since none of them exist yet.
 */
public record WidgetConfigResponse(
        UUID agentId,
        boolean configured,
        UUID publicId,
        boolean enabled,
        String title,
        String welcomeMessage,
        WidgetLauncherPosition launcherPosition,
        String themeColor,
        String placeholderText,
        String avatarUrl,
        String allowedOrigins,
        String embedSnippet,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
