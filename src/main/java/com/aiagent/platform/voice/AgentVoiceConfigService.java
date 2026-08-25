package com.aiagent.platform.voice;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.voice.dto.AgentVoiceConfigResponse;
import com.aiagent.platform.voice.dto.UpdateAgentVoiceConfigRequest;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per-agent voice configuration -- purely a configuration store, see {@link AgentVoiceConfig}'s
 * Javadoc for why nothing here ever changes {@code AgentRuntime}. Reuses the standard {@code
 * ORGANIZATION_MANAGE}/"any active member can read" RBAC split every other integration in this
 * codebase already uses.
 */
@Service
public class AgentVoiceConfigService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final AgentVoiceConfigRepository agentVoiceConfigRepository;

    public AgentVoiceConfigService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            AgentVoiceConfigRepository agentVoiceConfigRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.agentVoiceConfigRepository = agentVoiceConfigRepository;
    }

    @Transactional(readOnly = true)
    public AgentVoiceConfigResponse getConfig(UUID organizationId, UUID agentId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        requireSameOrganizationAgent(organizationId, agentId);
        return agentVoiceConfigRepository.findByAgentId(agentId).map(AgentVoiceConfigResponse::from).orElseGet(AgentVoiceConfigResponse::defaults);
    }

    @Transactional
    public AgentVoiceConfigResponse updateConfig(UUID organizationId, UUID agentId, Long callerId, UpdateAgentVoiceConfigRequest request) {
        requireManage(organizationId, callerId);
        requireSameOrganizationAgent(organizationId, agentId);

        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(agentId).orElseGet(() -> {
            AgentVoiceConfig created = new AgentVoiceConfig();
            created.setAgentId(agentId);
            return created;
        });
        config.setVoiceEnabled(request.voiceEnabled());
        config.setVoiceId(request.voiceId());
        if (request.language() != null && !request.language().isBlank()) {
            config.setLanguage(request.language());
        }
        if (request.speakingRate() != null) {
            config.setSpeakingRate(request.speakingRate());
        }
        config.setGreeting(request.greeting());
        config.setInterruptionEnabled(request.interruptionEnabled());
        if (request.maxCallDurationSeconds() != null) {
            config.setMaxCallDurationSeconds(request.maxCallDurationSeconds());
        }
        config.setFallbackMessage(request.fallbackMessage());
        config.setBusinessHoursStart(request.businessHoursStart());
        config.setBusinessHoursEnd(request.businessHoursEnd());
        if (request.businessHoursTimezone() != null && !request.businessHoursTimezone().isBlank()) {
            config.setBusinessHoursTimezone(request.businessHoursTimezone());
        }
        config.setAfterHoursBehavior(request.afterHoursBehavior());
        config.setTranscriptStorageEnabled(request.transcriptStorageEnabled());
        return AgentVoiceConfigResponse.from(agentVoiceConfigRepository.save(config));
    }

    private void requireSameOrganizationAgent(UUID organizationId, UUID agentId) {
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(InvalidVoiceAgentAssignmentException::new);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
