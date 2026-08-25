package com.aiagent.platform.voice;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboundCallScheduleRepository extends JpaRepository<OutboundCallSchedule, UUID> {

    Optional<OutboundCallSchedule> findByIdAndOrganizationId(UUID id, UUID organizationId);

    Optional<OutboundCallSchedule> findByVoiceSessionId(UUID voiceSessionId);

    Page<OutboundCallSchedule> findByOrganizationIdOrderByScheduledAtDesc(UUID organizationId, Pageable pageable);

    /** The entire job-queue poll query -- see {@code OutboundCallScheduler}. Ordered so the oldest-due call is attempted first. */
    List<OutboundCallSchedule> findByStatusInAndScheduledAtLessThanEqualOrderByScheduledAtAsc(
            List<OutboundCallScheduleStatus> statuses, LocalDateTime now);

    long countByOrganizationIdAndStatusAndCreatedAtAfter(UUID organizationId, OutboundCallScheduleStatus status, LocalDateTime after);
}
