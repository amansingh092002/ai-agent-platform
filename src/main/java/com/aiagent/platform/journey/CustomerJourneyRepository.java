package com.aiagent.platform.journey;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerJourneyRepository extends JpaRepository<CustomerJourney, UUID> {

    Optional<CustomerJourney> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<CustomerJourney> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<CustomerJourney> findByOrganizationIdAndTriggerTypeAndEnabledTrue(UUID organizationId, JourneyTriggerType triggerType);
}
