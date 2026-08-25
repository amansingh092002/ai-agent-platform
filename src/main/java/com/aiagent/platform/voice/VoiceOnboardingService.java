package com.aiagent.platform.voice;

import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns {@link OrganizationVoiceConnection} persistence -- the business-logic layer {@link
 * VoiceConnectionService} (the RBAC-checking facade) delegates to, mirroring {@code
 * WhatsAppOnboardingService}'s identical role split.
 *
 * <p>Unlike WhatsApp's Embedded Signup, there is no OAuth flow here at all: the platform operates
 * ONE Twilio account, and connecting simply assigns one of ITS numbers to an organization. {@link
 * #connect} still independently verifies the claimed number genuinely belongs to the platform's
 * Twilio account (via {@link TwilioApiClient#isOwnedPhoneNumber}) before ever persisting it --
 * never trusting a number an organization admin merely typed into a form.
 */
@Service
public class VoiceOnboardingService {

    private static final Logger log = LoggerFactory.getLogger(VoiceOnboardingService.class);

    private final OrganizationVoiceConnectionRepository connectionRepository;
    private final TwilioApiClient apiClient;

    public VoiceOnboardingService(OrganizationVoiceConnectionRepository connectionRepository, TwilioApiClient apiClient) {
        this.connectionRepository = connectionRepository;
        this.apiClient = apiClient;
    }

    @Transactional
    public void connect(UUID organizationId, String phoneNumber) {
        if (!apiClient.isOwnedPhoneNumber(phoneNumber)) {
            throw new VoiceIntegrationException(VoiceIntegrationException.Category.AUTHORIZATION_FAILED, "This phone number is not available for connection");
        }
        Optional<OrganizationVoiceConnection> existingForAnotherOrg = connectionRepository.findByPhoneNumber(phoneNumber);
        if (existingForAnotherOrg.isPresent() && !existingForAnotherOrg.get().getOrganizationId().equals(organizationId)) {
            log.warn("Voice phone number already connected to a different organization");
            throw new VoiceIntegrationException(VoiceIntegrationException.Category.AUTHORIZATION_FAILED, "This phone number is already connected to a different account");
        }

        OrganizationVoiceConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseGet(() -> {
                    OrganizationVoiceConnection created = new OrganizationVoiceConnection();
                    created.setOrganizationId(organizationId);
                    created.setProvider(VoiceProviderType.TWILIO);
                    return created;
                });
        connection.setPhoneNumber(phoneNumber);
        connection.setStatus(VoiceConnectionStatus.CONNECTED);
        connectionRepository.save(connection);
        log.info("Voice connected organizationId={}", organizationId);
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationVoiceConnection> getConnection(UUID organizationId) {
        return connectionRepository.findByOrganizationId(organizationId);
    }

    @Transactional
    public void disconnect(UUID organizationId) {
        OrganizationVoiceConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(VoiceConnectionNotFoundException::new);
        connection.setStatus(VoiceConnectionStatus.DISCONNECTED);
        connectionRepository.save(connection);
    }

    @Transactional
    public void setDefaultAgent(UUID organizationId, UUID agentId) {
        OrganizationVoiceConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(VoiceConnectionNotFoundException::new);
        connection.setDefaultAgentId(agentId);
        connectionRepository.save(connection);
    }

    @Transactional
    public void setTransferNumber(UUID organizationId, String transferPhoneNumber) {
        OrganizationVoiceConnection connection = connectionRepository.findByOrganizationId(organizationId)
                .orElseThrow(VoiceConnectionNotFoundException::new);
        connection.setTransferPhoneNumber(transferPhoneNumber);
        connectionRepository.save(connection);
    }
}
