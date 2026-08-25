package com.aiagent.platform.whatsapp;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves which organization and agent a WhatsApp message belongs to -- entirely server-side,
 * from Meta's own {@code phoneNumberId} routing key (see {@link
 * OrganizationWhatsAppConnection#getPhoneNumberId()}'s Javadoc: globally unique by a real DB
 * constraint). A customer's message can never specify or influence an organizationId, agentId,
 * another tenant, or another phone number -- see the phase's own explicit "Channel != Agent"
 * architectural principle and its "server determines all of these" requirement.
 *
 * <p>Returns empty (never throws) for every "cannot route safely" case -- an unrecognized phone
 * number, a connection that is not {@code CONNECTED}, or a connection with no default agent
 * assigned yet -- so {@code WhatsAppWebhookService} can always safely acknowledge the webhook and
 * skip processing rather than crash.
 */
@Component
public class ChannelAgentRouter {

    private static final Logger log = LoggerFactory.getLogger(ChannelAgentRouter.class);

    private final OrganizationWhatsAppConnectionRepository connectionRepository;

    public ChannelAgentRouter(OrganizationWhatsAppConnectionRepository connectionRepository) {
        this.connectionRepository = connectionRepository;
    }

    public Optional<ChannelRoutingResult> resolve(String phoneNumberId) {
        Optional<OrganizationWhatsAppConnection> connection = connectionRepository.findByPhoneNumberId(phoneNumberId);
        if (connection.isEmpty()) {
            log.warn("WhatsApp message received for an unrecognized phoneNumberId={}", phoneNumberId);
            return Optional.empty();
        }
        OrganizationWhatsAppConnection resolved = connection.get();
        if (resolved.getStatus() != WhatsAppConnectionStatus.CONNECTED) {
            log.warn(
                    "WhatsApp message received for a non-CONNECTED connection organizationId={} status={}",
                    resolved.getOrganizationId(), resolved.getStatus());
            return Optional.empty();
        }
        if (resolved.getDefaultAgentId() == null) {
            log.warn("WhatsApp message received for a connection with no default agent assigned organizationId={}", resolved.getOrganizationId());
            return Optional.empty();
        }
        return Optional.of(new ChannelRoutingResult(resolved.getOrganizationId(), resolved.getDefaultAgentId(), resolved));
    }
}
