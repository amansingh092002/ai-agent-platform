package com.aiagent.platform.widget;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.widget.dto.UpdateWidgetConfigRequest;
import com.aiagent.platform.widget.dto.WidgetConfigResponse;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin (organization-scoped) widget configuration management. Every operation follows the
 * exact same authorization sequence as {@link com.aiagent.platform.agent.AgentService}: resolve
 * the caller's active membership, check {@code AGENT_MANAGE} (write operations only), verify
 * the organization isn't archived (write operations only), then resolve the agent scoped to
 * that organization -- widget configuration is treated as part of managing the agent, not a
 * separate permission. All authorization decisions are delegated to {@link
 * OrganizationMembershipService}; no {@code @PreAuthorize}/{@code hasRole}/{@code hasAuthority}
 * anywhere.
 *
 * <p>Upsert semantics on write, matching {@code QuotaService#updateQuota}: the first write for
 * an agent creates its widget row (and mints its {@code publicId}); later calls update it in
 * place. There is deliberately no separate "create widget" endpoint.
 */
@Service
public class WidgetService {

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final WidgetConfigRepository widgetConfigRepository;
    private final String widgetBaseUrl;
    private final PlanLimitService planLimitService;

    public WidgetService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            WidgetConfigRepository widgetConfigRepository,
            @Value("${app.widget.base-url}") String widgetBaseUrl,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.widgetConfigRepository = widgetConfigRepository;
        this.widgetBaseUrl = widgetBaseUrl;
        this.planLimitService = planLimitService;
    }

    @Transactional(readOnly = true)
    public WidgetConfigResponse getWidget(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireAgent(organizationId, agentId);

        return widgetConfigRepository.findByAgentId(agentId)
                .map(this::toResponse)
                .orElseGet(() -> defaultResponse(agentId));
    }

    @Transactional
    public WidgetConfigResponse updateWidget(
            UUID organizationId, UUID agentId, Long userId, UpdateWidgetConfigRequest request) {
        WidgetConfig widget = resolveForWrite(organizationId, agentId, userId);
        widget.setTitle(request.title());
        widget.setWelcomeMessage(request.welcomeMessage());
        widget.setLauncherPosition(request.launcherPosition());
        widget.setThemeColor(request.themeColor());
        widget.setPlaceholderText(request.placeholderText());
        widget.setAvatarUrl(request.avatarUrl());
        widget.setAllowedOrigins(request.allowedOrigins());
        return toResponse(widgetConfigRepository.save(widget));
    }

    @Transactional
    public WidgetConfigResponse setEnabled(UUID organizationId, UUID agentId, Long userId, boolean enabled) {
        WidgetConfig widget = resolveForWrite(organizationId, agentId, userId);
        if (enabled) {
            // Only enabling is plan-gated -- disabling an already-configured widget must always
            // be allowed regardless of plan (e.g. after a downgrade), matching this phase's own
            // "never destroy/block existing configuration on downgrade" requirement.
            planLimitService.requireCapability(organizationId, BillingCapability.WIDGET);
        }
        widget.setEnabled(enabled);
        return toResponse(widgetConfigRepository.save(widget));
    }

    private WidgetConfig resolveForWrite(UUID organizationId, UUID agentId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        requireAgent(organizationId, agentId);

        return widgetConfigRepository.findByAgentId(agentId).orElseGet(() -> {
            WidgetConfig created = new WidgetConfig();
            created.setAgentId(agentId);
            created.setPublicId(UUID.randomUUID());
            return created;
        });
    }

    private Agent requireAgent(UUID organizationId, UUID agentId) {
        return agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
    }

    private WidgetConfigResponse defaultResponse(UUID agentId) {
        WidgetConfig defaults = new WidgetConfig();
        return new WidgetConfigResponse(
                agentId,
                false,
                null,
                false,
                defaults.getTitle(),
                defaults.getWelcomeMessage(),
                defaults.getLauncherPosition(),
                defaults.getThemeColor(),
                defaults.getPlaceholderText(),
                defaults.getAvatarUrl(),
                defaults.getAllowedOrigins(),
                null,
                null,
                null);
    }

    private WidgetConfigResponse toResponse(WidgetConfig widget) {
        return new WidgetConfigResponse(
                widget.getAgentId(),
                true,
                widget.getPublicId(),
                widget.isEnabled(),
                widget.getTitle(),
                widget.getWelcomeMessage(),
                widget.getLauncherPosition(),
                widget.getThemeColor(),
                widget.getPlaceholderText(),
                widget.getAvatarUrl(),
                widget.getAllowedOrigins(),
                buildEmbedSnippet(widget.getPublicId()),
                widget.getCreatedAt(),
                widget.getUpdatedAt());
    }

    private String buildEmbedSnippet(UUID publicId) {
        return "<script\n  src=\"" + widgetBaseUrl + "/widget.js\"\n  data-widget-id=\"" + publicId + "\">\n</script>";
    }
}
