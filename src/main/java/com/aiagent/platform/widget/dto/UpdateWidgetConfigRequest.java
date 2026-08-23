package com.aiagent.platform.widget.dto;

import com.aiagent.platform.widget.WidgetLauncherPosition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Full replacement of the widget's cosmetic/behavioral configuration (not a sparse/partial
 * patch), matching {@code UpdateAgentRequest}'s convention -- {@code enabled} changes via its
 * own dedicated {@code /enable}/{@code /disable} endpoints instead, matching {@code
 * UpdateAgentStatusRequest}'s equivalent split.
 */
public record UpdateWidgetConfigRequest(
        @NotBlank @Size(max = 150) String title,
        @Size(max = 500) String welcomeMessage,
        @NotNull WidgetLauncherPosition launcherPosition,
        @NotBlank @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "must be a hex color like #4F46E5") String themeColor,
        @NotBlank @Size(max = 200) String placeholderText,
        @Size(max = 500) String avatarUrl,
        @Size(max = 2000) String allowedOrigins) {
}
