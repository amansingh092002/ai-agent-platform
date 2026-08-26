package com.aiagent.platform.journey;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.dto.CreateJourneyRequest;
import com.aiagent.platform.journey.dto.JourneyActionAttemptResponse;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.journey.dto.JourneyResponse;
import com.aiagent.platform.journey.dto.JourneyStepInput;
import com.aiagent.platform.journey.dto.JourneyStepResponse;
import com.aiagent.platform.journey.dto.UpdateJourneyRequest;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The RBAC-checked CRUD facade the dashboard's Journey Builder (section 43) talks to. {@link
 * #create}/{@link #update} are the ONLY places {@code journey_steps} rows are written -- always a
 * full replace (delete-then-insert) rather than incremental step edits, which keeps step ordering
 * and id assignment simple and matches the phase's own "keep it visually simple" guidance. Editing
 * an already-running execution's behavior is impossible by construction -- see {@link
 * JourneyExecution}'s Javadoc on why the runner never reads these live rows directly.
 */
@Service
public class CustomerJourneyService {

    private static final String PERMISSION_JOURNEY_VIEW = "JOURNEY_VIEW";
    private static final String PERMISSION_JOURNEY_MANAGE = "JOURNEY_MANAGE";
    private static final List<JourneyStepType> TERMINAL_STEP_TYPES = List.of(JourneyStepType.END, JourneyStepType.HUMAN_HANDOFF);

    private final CustomerJourneyRepository journeyRepository;
    private final JourneyStepRepository stepRepository;
    private final JourneyExecutionRepository executionRepository;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final PlanLimitService planLimitService;
    private final AgentRepository agentRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public CustomerJourneyService(
            CustomerJourneyRepository journeyRepository,
            JourneyStepRepository stepRepository,
            JourneyExecutionRepository executionRepository,
            JourneyActionAttemptRepository actionAttemptRepository,
            OrganizationMembershipService organizationMembershipService,
            PlanLimitService planLimitService,
            AgentRepository agentRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.journeyRepository = journeyRepository;
        this.stepRepository = stepRepository;
        this.executionRepository = executionRepository;
        this.actionAttemptRepository = actionAttemptRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.planLimitService = planLimitService;
        this.agentRepository = agentRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public JourneyResponse create(UUID organizationId, Long callerId, CreateJourneyRequest request) {
        requireManage(organizationId, callerId);
        planLimitService.requireCapability(organizationId, BillingCapability.JOURNEY_AUTOMATION);
        requireSameOrganizationAgent(organizationId, request.defaultAgentId());
        validateSteps(request.steps());

        CustomerJourney journey = transactionTemplate.execute(status -> {
            CustomerJourney created = new CustomerJourney();
            created.setOrganizationId(organizationId);
            created.setName(request.name());
            created.setDescription(request.description());
            created.setTriggerType(request.triggerType());
            created.setDefaultAgentId(request.defaultAgentId());
            created.setMaxDurationMinutes(request.maxDurationMinutes() != null ? request.maxDurationMinutes() : 43_200);
            created.setEnabled(true);
            CustomerJourney saved = journeyRepository.save(created);
            saveSteps(saved.getId(), request.steps());
            return saved;
        });
        return toResponse(journey);
    }

    public JourneyResponse update(UUID organizationId, Long callerId, UUID journeyId, UpdateJourneyRequest request) {
        requireManage(organizationId, callerId);
        validateSteps(request.steps());

        CustomerJourney journey = transactionTemplate.execute(status -> {
            CustomerJourney existing = journeyRepository.findByIdAndOrganizationId(journeyId, organizationId).orElseThrow(JourneyNotFoundException::new);
            existing.setName(request.name());
            existing.setDescription(request.description());
            existing.setEnabled(request.enabled());
            if (request.maxDurationMinutes() != null) {
                existing.setMaxDurationMinutes(request.maxDurationMinutes());
            }
            CustomerJourney saved = journeyRepository.save(existing);
            stepRepository.deleteByJourneyId(saved.getId());
            saveSteps(saved.getId(), request.steps());
            return saved;
        });
        return toResponse(journey);
    }

    public void setEnabled(UUID organizationId, Long callerId, UUID journeyId, boolean enabled) {
        requireManage(organizationId, callerId);
        transactionTemplate.executeWithoutResult(status -> {
            CustomerJourney journey = journeyRepository.findByIdAndOrganizationId(journeyId, organizationId).orElseThrow(JourneyNotFoundException::new);
            journey.setEnabled(enabled);
            journeyRepository.save(journey);
        });
    }

    public JourneyResponse get(UUID organizationId, Long callerId, UUID journeyId) {
        requireView(organizationId, callerId);
        CustomerJourney journey = journeyRepository.findByIdAndOrganizationId(journeyId, organizationId).orElseThrow(JourneyNotFoundException::new);
        return toResponse(journey);
    }

    public List<JourneyResponse> list(UUID organizationId, Long callerId) {
        requireView(organizationId, callerId);
        return journeyRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId).stream().map(this::toResponse).toList();
    }

    public List<JourneyExecutionResponse> listExecutions(UUID organizationId, Long callerId, int limit) {
        requireView(organizationId, callerId);
        return executionRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId, PageRequest.of(0, Math.max(1, limit))).stream()
                .map(JourneyExecutionResponse::from).toList();
    }

    public JourneyExecutionResponse getExecution(UUID organizationId, Long callerId, UUID executionId) {
        requireView(organizationId, callerId);
        return JourneyExecutionResponse.from(
                executionRepository.findByIdAndOrganizationId(executionId, organizationId).orElseThrow(JourneyExecutionNotFoundException::new));
    }

    public List<JourneyActionAttemptResponse> listActionAttempts(UUID organizationId, Long callerId, UUID executionId) {
        requireView(organizationId, callerId);
        JourneyExecution execution = executionRepository.findByIdAndOrganizationId(executionId, organizationId).orElseThrow(JourneyExecutionNotFoundException::new);
        return actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(execution.getId()).stream().map(JourneyActionAttemptResponse::from).toList();
    }

    public void cancelExecution(UUID organizationId, Long callerId, UUID executionId) {
        requireManage(organizationId, callerId);
        transactionTemplate.executeWithoutResult(status -> {
            JourneyExecution execution = executionRepository.findByIdAndOrganizationId(executionId, organizationId).orElseThrow(JourneyExecutionNotFoundException::new);
            if (execution.getStatus() == JourneyExecutionStatus.PENDING) {
                execution.setStatus(JourneyExecutionStatus.CANCELED);
                execution.setEndedReason("MANUALLY_CANCELED");
                execution.setNextRunAt(null);
                executionRepository.save(execution);
            }
        });
    }

    private void saveSteps(UUID journeyId, List<JourneyStepInput> inputs) {
        int order = 0;
        for (JourneyStepInput input : inputs) {
            JourneyStep step = new JourneyStep();
            step.setId(UUID.randomUUID());
            step.setJourneyId(journeyId);
            step.setStepOrder(order++);
            step.setStepType(input.stepType());
            step.setPreferredChannel(input.preferredChannel());
            step.setFallbackChannels(input.fallbackChannels() == null || input.fallbackChannels().isEmpty()
                    ? null : objectMapper.writeValueAsString(input.fallbackChannels()));
            step.setWaitMinutes(input.waitMinutes());
            step.setPurpose(input.purpose());
            step.setTargetStage(input.targetStage());
            stepRepository.save(step);
        }
    }

    /** Backend validation (section 45's "backend must validate" requirement) -- a journey must end deterministically, never fall off the end of its step list into the runner's best-effort auto-complete. */
    private void validateSteps(List<JourneyStepInput> steps) {
        if (steps == null || steps.isEmpty()) {
            throw new InvalidJourneyDefinitionException("A journey requires at least one step");
        }
        JourneyStepInput last = steps.get(steps.size() - 1);
        if (!TERMINAL_STEP_TYPES.contains(last.stepType())) {
            throw new InvalidJourneyDefinitionException("A journey must end with an END or HUMAN_HANDOFF step");
        }
        for (JourneyStepInput step : steps) {
            if (step.stepType() == JourneyStepType.WAIT && (step.waitMinutes() == null || step.waitMinutes() <= 0)) {
                throw new InvalidJourneyDefinitionException("A WAIT step requires a positive waitMinutes value");
            }
            if (step.stepType() == JourneyStepType.SEND_MESSAGE && (step.purpose() == null || step.purpose().isBlank())) {
                throw new InvalidJourneyDefinitionException("A SEND_MESSAGE step requires a purpose");
            }
        }
    }

    private void requireSameOrganizationAgent(UUID organizationId, UUID agentId) {
        if (agentRepository.findByIdAndOrganizationId(agentId, organizationId).isEmpty()) {
            throw new InvalidJourneyDefinitionException("The default agent must belong to the same organization");
        }
    }

    private JourneyResponse toResponse(CustomerJourney journey) {
        List<JourneyStepResponse> steps = stepRepository.findByJourneyIdOrderByStepOrderAsc(journey.getId()).stream()
                .map(step -> JourneyStepResponse.from(step, deserializeChannels(step.getFallbackChannels())))
                .toList();
        return JourneyResponse.from(journey, steps);
    }

    @SuppressWarnings("unchecked")
    private List<ConversationChannel> deserializeChannels(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return (List<ConversationChannel>) (List<?>) objectMapper.readValue(
                json, objectMapper.getTypeFactory().constructCollectionType(List.class, ConversationChannel.class));
    }

    private void requireView(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_JOURNEY_VIEW);
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_JOURNEY_MANAGE);
    }
}
