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
}
