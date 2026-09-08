package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Starts a {@link JourneyExecution} for every enabled {@link CustomerJourney} matching a trusted
 * business event -- see the phase's own explicit "do not trigger based solely on LLM text"
 * requirement: every caller of {@link #onTrustedEvent} is an existing, already-authoritative
 * domain service ({@code LeadService}, {@code AppointmentService}) calling this immediately after
 * ITS OWN durable write, exactly mirroring how those same services already call {@code
 * OutcomeEventService#record} -- never the model's own output.
 *
 * <p><strong>Never throws</strong> -- a failure to start a journey must never fail the lead
 * capture / appointment booking that triggered it, matching {@code OutcomeEventService#record}'s
 * identical "never lose the real domain write" contract.
 */
@Service
public class JourneyTriggerService {

    private static final Logger log = LoggerFactory.getLogger(JourneyTriggerService.class);
    private static final List<JourneyExecutionStatus> ACTIVE_STATUSES =
            List.of(JourneyExecutionStatus.PENDING, JourneyExecutionStatus.PROCESSING);

    private final CustomerJourneyRepository journeyRepository;
    private final JourneyStepRepository stepRepository;
    private final JourneyExecutionRepository executionRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final int maxActiveExecutionsPerOrganization;
    private final int maxActiveExecutionsPerJourney;

    public JourneyTriggerService(
            CustomerJourneyRepository journeyRepository,
            JourneyStepRepository stepRepository,
            JourneyExecutionRepository executionRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${app.journey.max-active-executions-per-organization:500}") int maxActiveExecutionsPerOrganization,
            @Value("${app.journey.max-active-executions-per-journey:200}") int maxActiveExecutionsPerJourney) {
        this.journeyRepository = journeyRepository;
        this.stepRepository = stepRepository;
        this.executionRepository = executionRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxActiveExecutionsPerOrganization = maxActiveExecutionsPerOrganization;
        this.maxActiveExecutionsPerJourney = maxActiveExecutionsPerJourney;
    }

    public void onTrustedEvent(
            UUID organizationId, UUID agentId, JourneyTriggerType triggerType, UUID customerId, UUID leadId, ConversationChannel sourceChannel) {
        onTrustedEvent(organizationId, agentId, triggerType, customerId, leadId, sourceChannel, false);
    }

    /**
     * Phase Q1.1: {@code isEvaluation=true} only from {@code JourneyEvaluationExecutor} -- marks
     * the created execution atomically, in this SAME write, so there is never a window where a
     * real-but-unmarked evaluation execution sits claimable by the real {@code JourneyScheduler}
     * (see {@code V34}'s migration comment for the manual-E2E-discovered race this closes). Every
     * existing caller (via the 6-arg overload above) is completely unaffected.
     */
    public void onTrustedEvent(
            UUID organizationId, UUID agentId, JourneyTriggerType triggerType, UUID customerId, UUID leadId, ConversationChannel sourceChannel,
            boolean isEvaluation) {
        if (customerId == null) {
            return;
        }
        try {
            List<CustomerJourney> journeys = journeyRepository.findByOrganizationIdAndTriggerTypeAndEnabledTrue(organizationId, triggerType);
            for (CustomerJourney journey : journeys) {
                startExecution(journey, agentId, customerId, leadId, sourceChannel, isEvaluation);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to evaluate journey triggers organizationId={} triggerType={}", organizationId, triggerType, ex);
        }
    }

    private void startExecution(CustomerJourney journey, UUID agentId, UUID customerId, UUID leadId, ConversationChannel sourceChannel, boolean isEvaluation) {
        if (leadId != null && executionRepository.findByJourneyIdAndLeadId(journey.getId(), leadId).isPresent()) {
            return;
        }
        long activeForOrg = executionRepository.countByOrganizationIdAndStatusIn(journey.getOrganizationId(), ACTIVE_STATUSES);
        if (activeForOrg >= maxActiveExecutionsPerOrganization) {
            log.warn("Journey execution limit reached for organization organizationId={}", journey.getOrganizationId());
            return;
        }
        long activeForJourney = executionRepository.countByJourneyIdAndStatusIn(journey.getId(), ACTIVE_STATUSES);
        if (activeForJourney >= maxActiveExecutionsPerJourney) {
            log.warn("Journey execution limit reached for journey journeyId={}", journey.getId());
            return;
        }

        List<JourneyStep> steps = stepRepository.findByJourneyIdOrderByStepOrderAsc(journey.getId());
        if (steps.isEmpty()) {
            return;
        }
        List<JourneyStepSnapshot> snapshot = steps.stream()
                .map(s -> JourneyStepSnapshot.from(s, deserializeChannelList(s.getFallbackChannels())))
                .toList();

        LocalDateTime now = LocalDateTime.now();
        transactionTemplate.executeWithoutResult(status -> {
            JourneyExecution execution = new JourneyExecution();
            execution.setOrganizationId(journey.getOrganizationId());
            execution.setJourneyId(journey.getId());
            execution.setJourneyVersion(journey.getVersion());
            execution.setStepsSnapshot(serializeSteps(snapshot));
            execution.setCustomerId(customerId);
            execution.setLeadId(leadId);
            execution.setAgentId(agentId != null ? agentId : journey.getDefaultAgentId());
            execution.setSourceChannel(sourceChannel);
            execution.setPrimaryChannel(sourceChannel);
            execution.setStage(CustomerJourneyStage.NEW);
            execution.setCurrentStepOrder(snapshot.get(0).stepOrder());
            execution.setStatus(JourneyExecutionStatus.PENDING);
            execution.setNextRunAt(now);
            execution.setEvaluation(isEvaluation);
            execution.setTimezone("UTC");
            execution.setStartedAt(now);
            execution.setExpiresAt(now.plusMinutes(journey.getMaxDurationMinutes()));
            executionRepository.save(execution);
        });
    }

    private String serializeSteps(List<JourneyStepSnapshot> steps) {
        return objectMapper.writeValueAsString(steps);
    }

    @SuppressWarnings("unchecked")
    private List<ConversationChannel> deserializeChannelList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return (List<ConversationChannel>) (List<?>) objectMapper.readValue(
                json, objectMapper.getTypeFactory().constructCollectionType(List.class, ConversationChannel.class));
    }
}
