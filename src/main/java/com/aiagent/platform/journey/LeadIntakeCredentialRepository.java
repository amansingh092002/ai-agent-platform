package com.aiagent.platform.journey;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeadIntakeCredentialRepository extends JpaRepository<LeadIntakeCredential, UUID> {

    Optional<LeadIntakeCredential> findByOrganizationId(UUID organizationId);

    /** The ONLY lookup the public intake endpoint performs -- by the exact SHA-256 digest of the presented key, never by any caller-asserted organization id (section 19). */
    Optional<LeadIntakeCredential> findByHashedApiKey(String hashedApiKey);
}
