package com.aiagent.platform.analytics;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationOutcomeValueConfigRepository extends JpaRepository<OrganizationOutcomeValueConfig, UUID> {

    Optional<OrganizationOutcomeValueConfig> findByOrganizationId(UUID organizationId);
}
