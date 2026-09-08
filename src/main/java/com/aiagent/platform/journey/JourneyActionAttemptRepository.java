package com.aiagent.platform.journey;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface JourneyActionAttemptRepository extends JpaRepository<JourneyActionAttempt, UUID> {

    List<JourneyActionAttempt> findByExecutionIdOrderByCreatedAtAsc(UUID executionId);

    /** Used to fill in the real decision/outcome after {@link #insertIfAbsent} has claimed the placeholder row -- see {@link JourneyExecutionRunner}. */
    java.util.Optional<JourneyActionAttempt> findByExecutionIdAndStepIdAndAttemptNumber(UUID executionId, UUID stepId, int attemptNumber);

    /** Phase Q1: {@code ConditionContextBuilder}'s {@code LAST_INTERACTION_CHANNEL}/{@code LAST_INTERACTION_AT}/{@code LAST_INTERACTION_DIRECTION} fields. */
    java.util.Optional<JourneyActionAttempt> findTopByExecutionIdOrderByCreatedAtDesc(UUID executionId);

    /**
     * The idempotency guard from section 30, applied as a genuine Postgres {@code INSERT ... ON
     * CONFLICT DO NOTHING} -- never a Java-level "check then insert" -- mirroring {@code
     * WhatsAppInboundEventRepository#insertIfAbsent}'s identical reasoning. Returns the number of
     * rows actually inserted: {@code 1} means this is genuinely the first time this exact
     * (execution, step, attempt) has been recorded and the caller may proceed to actually dispatch
     * the action; {@code 0} means another worker already claimed this exact attempt and the
     * caller must NOT dispatch again.
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO journey_action_attempts "
            + "(id, organization_id, execution_id, step_id, attempt_number, requested_channel, decision, outcome, created_at) "
            + "VALUES (gen_random_uuid(), :organizationId, :executionId, :stepId, :attemptNumber, :requestedChannel, 'AVAILABLE', 'SKIPPED', :now) "
            + "ON CONFLICT (execution_id, step_id, attempt_number) DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(
            @Param("organizationId") UUID organizationId,
            @Param("executionId") UUID executionId,
            @Param("stepId") UUID stepId,
            @Param("attemptNumber") int attemptNumber,
            @Param("requestedChannel") String requestedChannel,
            @Param("now") LocalDateTime now);

    long countByOrganizationIdAndSelectedChannelAndOutcomeAndCreatedAtAfter(
            UUID organizationId, com.aiagent.platform.conversation.ConversationChannel selectedChannel, JourneyActionOutcome outcome, LocalDateTime after);
}
