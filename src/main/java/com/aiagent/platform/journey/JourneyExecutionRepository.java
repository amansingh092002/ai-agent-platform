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

    /** Phase Q1.1: {@code JourneyScheduler}'s own due-execution poll -- deliberately excludes {@code isEvaluation} rows (see {@link #claimDue}'s Javadoc) so the production scheduler never even attempts to claim one. */
    List<JourneyExecution> findByStatusAndNextRunAtLessThanEqualAndIsEvaluationFalseOrderByNextRunAtAsc(
            JourneyExecutionStatus status, LocalDateTime now, Pageable pageable);

    long countByOrganizationIdAndStatusIn(UUID organizationId, List<JourneyExecutionStatus> statuses);

    long countByJourneyIdAndStatusIn(UUID journeyId, List<JourneyExecutionStatus> statuses);

    Optional<JourneyExecution> findByJourneyIdAndLeadId(UUID journeyId, UUID leadId);

    /** Phase Q1.1: how {@code JourneyEvaluationExecutor} finds the execution its own trusted-event trigger just created for one evaluation case's own isolated customer. */
    Optional<JourneyExecution> findTopByJourneyIdAndCustomerIdOrderByCreatedAtDesc(UUID journeyId, UUID customerId);

    /**
     * The entire multi-instance-safety mechanism for {@link JourneyScheduler} (section 31) -- one
     * atomic conditional {@code UPDATE}, mirroring {@code OAuthStateRepository#claim} exactly.
     * Two backend instances racing on the same due execution can never both receive {@code 1}:
     * whichever transaction's {@code UPDATE} commits first wins, and the loser sees {@code
     * status <> 'PENDING'} and gets 0 rows affected. No {@code synchronized}, no in-JVM lock, no
     * {@code SELECT ... FOR UPDATE} held across the network call that follows.
     *
     * <p><strong>Phase Q1.1 safety fix:</strong> {@code AND is_evaluation = false} makes it
     * structurally impossible for this, the REAL production claim path, to ever claim a row
     * {@code JourneyEvaluationExecutor} created -- found via manual E2E, where the real background
     * {@code JourneyScheduler} raced the evaluation harness's own dry-run-aware claim and won,
     * meaning it would otherwise have processed an evaluation execution for REAL (non-dry-run).
     * See {@link #claimEvaluationDue} for the evaluation-only counterpart.
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = "UPDATE journey_executions SET status = 'PROCESSING', processing_started_at = :now, updated_at = now() "
            + "WHERE id = :id AND status = 'PENDING' AND next_run_at <= :now AND is_evaluation = false",
            nativeQuery = true)
    int claimDue(@Param("id") UUID id, @Param("now") LocalDateTime now);

    /** The evaluation-only mirror of {@link #claimDue} -- identical atomic-claim mechanism, but requires {@code is_evaluation = true} instead, so ONLY {@code JourneyEvaluationExecutor} can ever claim an evaluation execution, and the real production scheduler structurally never can. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = "UPDATE journey_executions SET status = 'PROCESSING', processing_started_at = :now, updated_at = now() "
            + "WHERE id = :id AND status = 'PENDING' AND next_run_at <= :now AND is_evaluation = true",
            nativeQuery = true)
    int claimEvaluationDue(@Param("id") UUID id, @Param("now") LocalDateTime now);

    /** {@link JourneyScheduler}'s stuck-{@code PROCESSING}-row recovery sweep (section 47) -- a row this old was claimed by a worker that never came back. */
    List<JourneyExecution> findByStatusAndProcessingStartedAtLessThan(JourneyExecutionStatus status, LocalDateTime cutoff);
}
