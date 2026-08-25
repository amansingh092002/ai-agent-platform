package com.aiagent.platform.calendar;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationCalendarConnectionRepository extends JpaRepository<OrganizationCalendarConnection, UUID> {

    Optional<OrganizationCalendarConnection> findByOrganizationIdAndProvider(UUID organizationId, CalendarProvider provider);
}
