package com.aiagent.platform.guardrail;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationGuardrailPolicyRepository extends JpaRepository<OrganizationGuardrailPolicy, UUID> {

    Optional<OrganizationGuardrailPolicy> findByOrganizationId(UUID organizationId);
}
