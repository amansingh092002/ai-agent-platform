package com.aiagent.platform.widget;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * The embeddable chat widget's configuration for exactly one {@link com.aiagent.platform.agent.Agent}
 * -- at most one row per agent (enforced by {@code uq_widget_configs_agent_id}). Never carries
 * anything private: no system prompt, no provider/model, no quota data -- see {@code
 * PublicWidgetConfigResponse} for the exact, deliberately narrow subset ever returned to an
 * anonymous website visitor.
 *
 * <p>{@link #publicId} is a second, independent random identifier -- deliberately NOT the same
 * value as {@link #id} or {@link #agentId} -- so a widget's public embed identifier can, in a
 * future phase, be rotated (e.g. after a leak) without touching the agent or recreating this
 * row. See the V8 migration's comment for why {@code Agent.id} itself was judged safe to expose
 * publicly at the time (no separate public id existed yet); the widget system is exactly the
 * "credential-style rotation becomes a real requirement" case that comment anticipated.
 */
@Entity
@Table(name = "widget_configs")
public class WidgetConfig extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "agent_id", nullable = false)
    private UUID agentId;

    @NotNull
    @Column(name = "public_id", nullable = false)
    private UUID publicId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = false;

    @NotBlank
    @Size(max = 150)
    @Column(name = "title", nullable = false, length = 150)
    private String title = "Chat with us";

    @Size(max = 500)
    @Column(name = "welcome_message", length = 500)
    private String welcomeMessage;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "launcher_position", nullable = false, length = 20)
    private WidgetLauncherPosition launcherPosition = WidgetLauncherPosition.BOTTOM_RIGHT;

    @NotBlank
    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "must be a hex color like #4F46E5")
    @Column(name = "theme_color", nullable = false, length = 7)
    private String themeColor = "#4F46E5";

    @NotBlank
    @Size(max = 200)
    @Column(name = "placeholder_text", nullable = false, length = 200)
    private String placeholderText = "Type a message...";

    @Size(max = 500)
    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    /**
     * Comma-separated list of {@code scheme://host[:port]} origins allowed to use this widget,
     * or {@code null}/blank for unrestricted (the default -- see {@link
     * com.aiagent.platform.widget.PublicWidgetService} for enforcement). Optional by design: a
     * first-time widget setup should not require configuring this to work at all.
     */
    @Size(max = 2000)
    @Column(name = "allowed_origins", columnDefinition = "text")
    private String allowedOrigins;

    public UUID getId() {
        return id;
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public void setPublicId(UUID publicId) {
        this.publicId = publicId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getWelcomeMessage() {
        return welcomeMessage;
    }

    public void setWelcomeMessage(String welcomeMessage) {
        this.welcomeMessage = welcomeMessage;
    }

    public WidgetLauncherPosition getLauncherPosition() {
        return launcherPosition;
    }

    public void setLauncherPosition(WidgetLauncherPosition launcherPosition) {
        this.launcherPosition = launcherPosition;
    }

    public String getThemeColor() {
        return themeColor;
    }

    public void setThemeColor(String themeColor) {
        this.themeColor = themeColor;
    }

    public String getPlaceholderText() {
        return placeholderText;
    }

    public void setPlaceholderText(String placeholderText) {
        this.placeholderText = placeholderText;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public String getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(String allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }
}
