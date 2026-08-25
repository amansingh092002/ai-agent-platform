package com.aiagent.platform.voice;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.voice.dto.VoiceConnectionResponse;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** The authorization-checking facade {@link VoiceConnectionController} calls -- mirrors {@code WhatsAppConnectionService} exactly. */
@Service
public class VoiceConnectionService {

    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final VoiceOnboardingService onboardingService;
    private final PlanLimitService planLimitService;
    private final AgentRepository agentRepository;
    private final RealtimeVoiceAvailability realtimeVoiceAvailability;

    public VoiceConnectionService(
            OrganizationMembershipService organizationMembershipService,
            VoiceOnboardingService onboardingService,
            PlanLimitService planLimitService,
            AgentRepository agentRepository,
            RealtimeVoiceAvailability realtimeVoiceAvailability) {
        this.organizationMembershipService = organizationMembershipService;
        this.onboardingService = onboardingService;
        this.planLimitService = planLimitService;
        this.agentRepository = agentRepository;
        this.realtimeVoiceAvailability = realtimeVoiceAvailability;
    }

    /** Plan-gated (see {@code PlanLimitService}'s Javadoc). Read/disconnect/default-agent/transfer-number are NOT plan-gated -- an already-connected number must remain manageable after a downgrade. */
    public void connect(UUID organizationId, Long callerId, String phoneNumber) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.VOICE);
        onboardingService.connect(organizationId, phoneNumber);
    }

    public VoiceConnectionResponse getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        boolean realtimeAvailable = realtimeVoiceAvailability.isAvailable();
        boolean llmStreamingAvailable = realtimeVoiceAvailability.isLlmStreamingAvailable();
        return onboardingService.getConnection(organizationId)
                .map(connection -> VoiceConnectionResponse.from(connection, realtimeAvailable, llmStreamingAvailable))
                .orElseGet(() -> VoiceConnectionResponse.notConnected(realtimeAvailable, llmStreamingAvailable));
    }

    public void disconnect(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        onboardingService.disconnect(organizationId);
    }

    /** {@code agentId} must belong to the SAME organization -- validated here, server-side, never trusting the caller's claim. */
    public void setDefaultAgent(UUID organizationId, Long callerId, UUID agentId) {
        requireManage(organizationId, callerId);
        agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(InvalidVoiceAgentAssignmentException::new);
        onboardingService.setDefaultAgent(organizationId, agentId);
    }

    public void setTransferNumber(UUID organizationId, Long callerId, String transferPhoneNumber) {
        requireManage(organizationId, callerId);
        onboardingService.setTransferNumber(organizationId, transferPhoneNumber);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
    }
}
