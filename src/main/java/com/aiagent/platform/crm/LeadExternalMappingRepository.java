package com.aiagent.platform.crm;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeadExternalMappingRepository extends JpaRepository<LeadExternalMapping, UUID> {

    Optional<LeadExternalMapping> findByLeadIdAndProvider(UUID leadId, CrmProviderType provider);

    /** Tenant-scoped lookup for callers (like {@code CrmSyncService#addNote}) that take a bare {@code leadId} from a source not already guaranteed to be organization-scoped -- see that method's Javadoc. */
    Optional<LeadExternalMapping> findByLeadIdAndOrganizationIdAndProvider(UUID leadId, UUID organizationId, CrmProviderType provider);
}
