package com.aiagent.platform.journey;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface JourneyExecutionRepository extends JpaRepository<JourneyExecution, UUID> {

    Optional<JourneyExecution> findByIdAndOrganizationId(UUID id, UUID organizationId);

    List<JourneyExecution> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId, Pageable pageable);

    List<JourneyExecution> findByJourneyIdOrderByCreatedAtDesc(UUID journeyId);

    List<JourneyExecution> findByOrganizationIdAndCustomerIdOrderByCreatedAtDesc(UUID organizationId, UUID customerId);

    List<JourneyExecution> findByCustomerIdAndStatus(UUID customerId, JourneyExecutionStatus status);

    List<JourneyExecution> findByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc(
            JourneyExecutionStatus status, LocalDateTime now, Pageable pageable);

    long countByOrganizationIdAndStatusIn(UUID organizationId, List<JourneyExecutionStatus> statuses);

    long countByJourneyIdAndStatusIn(UUID journeyId, List<JourneyExecutionStatus> statuses);

    Optional<JourneyExecution> findByJourneyIdAndLeadId(UUID journeyId, UUID leadId);

    /**
     * The entire multi-instance-safety mechanism for {@link JourneyScheduler} (section 31) -- one
     * atomic conditional {@code UPDATE}, mirroring {@code OAuthStateRepository#claim} exactly.
     * Two backend instances racing on the same due execution can never both receive {@code 1}:
     * whichever transaction's {@code UPDATE} commits first wins, and the loser sees {@code
     * status <> 'PENDING'} and gets 0 rows affected. No {@code synchronized}, no in-JVM lock, no
     * {@code SELECT ... FOR UPDATE} held across the network call that follows.
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = "UPDATE journey_executions SET status = 'PROCESSING', updated_at = now() "
            + "WHERE id = :id AND status = 'PENDING' AND next_run_at <= :now",
            nativeQuery = true)
    int claimDue(@Param("id") UUID id, @Param("now") LocalDateTime now);
}
