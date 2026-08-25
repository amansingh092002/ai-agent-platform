package com.aiagent.platform.voice;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves which organization and agent an inbound call belongs to -- entirely server-side, from
 * the business number Twilio reports was called (its own {@code To} field, the number the
 * customer actually dialed), which is globally unique per {@link
 * OrganizationVoiceConnection#getPhoneNumber()}'s Javadoc). A caller can never specify or
 * influence an organizationId, agentId, another tenant, or another business's phone number via
 * spoken content -- mirrors {@code ChannelAgentRouter}'s identical "Channel != Agent" role for
 * WhatsApp exactly.
 *
 * <p>Returns empty (never throws) for every "cannot route safely" case -- an unrecognized
 * business number, a connection that is not {@code CONNECTED}, or a connection with no default
 * agent assigned yet -- so {@code VoiceWebhookController} can always safely reject the call
 * (see {@code TwiMLBuilder#reject}) rather than crash.
 */
@Component
public class VoiceChannelRouter {

    private static final Logger log = LoggerFactory.getLogger(VoiceChannelRouter.class);

    private final OrganizationVoiceConnectionRepository connectionRepository;

    public VoiceChannelRouter(OrganizationVoiceConnectionRepository connectionRepository) {
        this.connectionRepository = connectionRepository;
    }

    public Optional<VoiceRoutingResult> resolve(String businessPhoneNumber) {
        Optional<OrganizationVoiceConnection> connection = connectionRepository.findByPhoneNumber(businessPhoneNumber);
        if (connection.isEmpty()) {
            log.warn("Voice call received for an unrecognized business phone number");
            return Optional.empty();
        }
        OrganizationVoiceConnection resolved = connection.get();
        if (resolved.getStatus() != VoiceConnectionStatus.CONNECTED) {
            log.warn("Voice call received for a non-CONNECTED connection organizationId={} status={}", resolved.getOrganizationId(), resolved.getStatus());
            return Optional.empty();
        }
        if (resolved.getDefaultAgentId() == null) {
            log.warn("Voice call received for a connection with no default agent assigned organizationId={}", resolved.getOrganizationId());
            return Optional.empty();
        }
        return Optional.of(new VoiceRoutingResult(resolved.getOrganizationId(), resolved.getDefaultAgentId(), resolved));
    }
}
