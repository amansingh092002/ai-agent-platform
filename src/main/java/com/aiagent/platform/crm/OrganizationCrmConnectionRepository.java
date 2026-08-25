package com.aiagent.platform.crm;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationCrmConnectionRepository extends JpaRepository<OrganizationCrmConnection, UUID> {

    Optional<OrganizationCrmConnection> findByOrganizationIdAndProvider(UUID organizationId, CrmProviderType provider);
}
