package com.aiagent.platform.voice;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationVoiceConnectionRepository extends JpaRepository<OrganizationVoiceConnection, UUID> {

    Optional<OrganizationVoiceConnection> findByOrganizationId(UUID organizationId);

    /** The routing lookup {@code VoiceChannelRouter} relies on -- {@code phoneNumber} is globally unique (see the entity's Javadoc), so this can never resolve to more than one organization. */
    Optional<OrganizationVoiceConnection> findByPhoneNumber(String phoneNumber);
}
