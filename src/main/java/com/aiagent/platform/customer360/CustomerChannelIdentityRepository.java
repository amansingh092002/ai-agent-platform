package com.aiagent.platform.customer360;

import com.aiagent.platform.conversation.ConversationChannel;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerChannelIdentityRepository extends JpaRepository<CustomerChannelIdentity, UUID> {

    Optional<CustomerChannelIdentity> findByOrganizationIdAndChannelAndExternalIdentity(
            UUID organizationId, ConversationChannel channel, String externalIdentity);

    List<CustomerChannelIdentity> findByOrganizationIdAndCustomerId(UUID organizationId, UUID customerId);

    /**
     * The one query behind the phase's "same verified phone number" trusted-match rule -- see
     * {@link CustomerChannelIdentity}'s Javadoc. Only ever called with a phone-native channel
     * ({@code WHATSAPP}/{@code VOICE}) and only ever consulted for {@link
     * CustomerChannelIdentity#isVerified()} rows, by {@link CustomerIdentityService}.
     */
    List<CustomerChannelIdentity> findByOrganizationIdAndChannelInAndExternalIdentityAndVerifiedTrue(
            UUID organizationId, List<ConversationChannel> channels, String externalIdentity);
}
