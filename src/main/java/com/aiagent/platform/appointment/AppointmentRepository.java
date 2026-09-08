package com.aiagent.platform.appointment;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    List<Appointment> findByAgentIdAndStatusAndStartTimeLessThanAndEndTimeGreaterThan(
            UUID agentId, AppointmentStatus status, Instant rangeEnd, Instant rangeStart);

    @Query("select case when count(a) > 0 then true else false end from Appointment a "
            + "where a.agentId = :agentId and a.status = 'BOOKED' and a.startTime < :endTime and a.endTime > :startTime")
    boolean existsOverlapping(@Param("agentId") UUID agentId, @Param("startTime") Instant startTime, @Param("endTime") Instant endTime);

    /** Prefer this over plain {@code findById} + an assumed organization check: scoping is enforced by the query itself (Phase O). */
    java.util.Optional<Appointment> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** Dashboard listing/drill-down (Phase O) -- {@code agentId} is an optional filter, matching {@code LeadRepository}'s identical convention. */
    List<Appointment> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    List<Appointment> findByOrganizationIdAndAgentIdOrderByCreatedAtDesc(UUID organizationId, UUID agentId);

    /** Phase Q1: Customer 360 timeline + the {@code appointment.status}/{@code appointment.scheduledAt} condition fields -- see {@code ConditionContextBuilder}. */
    List<Appointment> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(UUID organizationId, UUID customerId);

    java.util.Optional<Appointment> findTopByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(UUID organizationId, UUID customerId);
}
