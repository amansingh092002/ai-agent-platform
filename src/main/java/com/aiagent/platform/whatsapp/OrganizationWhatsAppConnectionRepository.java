package com.aiagent.platform.whatsapp;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationWhatsAppConnectionRepository extends JpaRepository<OrganizationWhatsAppConnection, UUID> {

    Optional<OrganizationWhatsAppConnection> findByOrganizationId(UUID organizationId);

    /** The routing lookup {@code ChannelAgentRouter} relies on -- {@code phoneNumberId} is Meta's own routing key and is globally unique (see the entity's Javadoc), so this can never resolve to more than one organization. */
    Optional<OrganizationWhatsAppConnection> findByPhoneNumberId(String phoneNumberId);
}
