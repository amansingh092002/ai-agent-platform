package com.aiagent.platform.admin;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClientInvitationRepository extends JpaRepository<ClientInvitation, UUID> {

    Optional<ClientInvitation> findByTokenHash(String tokenHash);

    Optional<ClientInvitation> findTopByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);
}
