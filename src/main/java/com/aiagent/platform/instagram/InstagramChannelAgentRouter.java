package com.aiagent.platform.instagram;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves which organization and agent an Instagram message belongs to -- entirely server-side,
 * from Meta's own {@code instagramBusinessAccountId} routing key (see {@link
 * OrganizationInstagramConnection#getInstagramBusinessAccountId()}'s Javadoc: globally unique by
 * a real DB constraint). A customer's message can never specify or influence an organizationId,
 * agentId, another tenant, or another Instagram account -- mirrors {@code ChannelAgentRouter}
 * (WhatsApp)'s identical "server determines all of these" architectural principle.
 *
 * <p>Returns empty (never throws) for every "cannot route safely" case -- an unrecognized
 * business account id, a connection that is not {@code CONNECTED}, or a connection with no
 * default agent assigned yet -- so {@code InstagramWebhookService} can always safely acknowledge
 * the webhook and skip processing rather than crash.
 */
@Component
public class InstagramChannelAgentRouter {

    private static final Logger log = LoggerFactory.getLogger(InstagramChannelAgentRouter.class);

    private final OrganizationInstagramConnectionRepository connectionRepository;

    public InstagramChannelAgentRouter(OrganizationInstagramConnectionRepository connectionRepository) {
        this.connectionRepository = connectionRepository;
    }

    public Optional<InstagramChannelRoutingResult> resolve(String instagramBusinessAccountId) {
        Optional<OrganizationInstagramConnection> connection =
                connectionRepository.findByInstagramBusinessAccountId(instagramBusinessAccountId);
        if (connection.isEmpty()) {
            log.warn("Instagram message received for an unrecognized instagramBusinessAccountId={}", instagramBusinessAccountId);
            return Optional.empty();
        }
        OrganizationInstagramConnection resolved = connection.get();
        if (resolved.getStatus() != InstagramConnectionStatus.CONNECTED) {
            log.warn(
                    "Instagram message received for a non-CONNECTED connection organizationId={} status={}",
                    resolved.getOrganizationId(), resolved.getStatus());
            return Optional.empty();
        }
        if (resolved.getDefaultAgentId() == null) {
            log.warn("Instagram message received for a connection with no default agent assigned organizationId={}", resolved.getOrganizationId());
            return Optional.empty();
        }
        return Optional.of(new InstagramChannelRoutingResult(resolved.getOrganizationId(), resolved.getDefaultAgentId(), resolved));
    }
}
