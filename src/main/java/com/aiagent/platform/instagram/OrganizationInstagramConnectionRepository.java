package com.aiagent.platform.instagram;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationInstagramConnectionRepository extends JpaRepository<OrganizationInstagramConnection, UUID> {

    Optional<OrganizationInstagramConnection> findByOrganizationId(UUID organizationId);

    Optional<OrganizationInstagramConnection> findByInstagramBusinessAccountId(String instagramBusinessAccountId);
}
