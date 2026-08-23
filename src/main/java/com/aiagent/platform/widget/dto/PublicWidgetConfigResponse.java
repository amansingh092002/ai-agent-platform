package com.aiagent.platform.widget.dto;

import com.aiagent.platform.widget.WidgetLauncherPosition;
import java.util.UUID;

/**
 * The ONLY fields an anonymous website visitor's browser ever receives about a widget.
 * Deliberately excludes: {@code agentId}/any database id other than the public one already in
 * the URL, {@code organizationId}, {@code allowedOrigins} (would help an attacker probe which
 * domains are permitted), {@code enabled} (a disabled widget 404s instead -- see {@code
 * WidgetNotFoundException}), and timestamps. There is nothing here an agent's system prompt,
 * provider/model, or quota configuration could ever leak through, because none of those fields
 * exist on this type at all.
 */
public record PublicWidgetConfigResponse(
        UUID publicId,
        String title,
        String welcomeMessage,
        WidgetLauncherPosition launcherPosition,
        String themeColor,
        String placeholderText,
        String avatarUrl) {
}
