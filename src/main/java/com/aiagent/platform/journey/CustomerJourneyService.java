package com.aiagent.platform.journey;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.billing.BillingCapability;
import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.dto.CreateJourneyRequest;
import com.aiagent.platform.journey.dto.JourneyActionAttemptResponse;
import com.aiagent.platform.journey.dto.JourneyConditionEvaluationResponse;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.journey.dto.JourneyResponse;
import com.aiagent.platform.journey.dto.JourneyStepInput;
import com.aiagent.platform.journey.dto.JourneyStepResponse;
import com.aiagent.platform.journey.dto.UpdateJourneyRequest;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private static final List<ConditionOperator> NO_VALUE_OPERATORS =
            List.of(ConditionOperator.IS_TRUE, ConditionOperator.IS_FALSE, ConditionOperator.IS_PRESENT, ConditionOperator.IS_NOT_PRESENT);

    private final CustomerJourneyRepository journeyRepository;
    private final JourneyStepRepository stepRepository;
    private final JourneyExecutionRepository executionRepository;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final JourneyConditionEvaluationRepository conditionEvaluationRepository;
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
            JourneyConditionEvaluationRepository conditionEvaluationRepository,
            OrganizationMembershipService organizationMembershipService,
            PlanLimitService planLimitService,
            AgentRepository agentRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.journeyRepository = journeyRepository;
        this.stepRepository = stepRepository;
        this.executionRepository = executionRepository;
        this.actionAttemptRepository = actionAttemptRepository;
        this.conditionEvaluationRepository = conditionEvaluationRepository;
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

    /** Section 44's condition-evaluation trace for the Journey Execution detail page. */
    public List<JourneyConditionEvaluationResponse> listConditionEvaluations(UUID organizationId, Long callerId, UUID executionId) {
        requireView(organizationId, callerId);
        JourneyExecution execution = executionRepository.findByIdAndOrganizationId(executionId, organizationId).orElseThrow(JourneyExecutionNotFoundException::new);
        return conditionEvaluationRepository.findByExecutionIdOrderByCreatedAtAsc(execution.getId()).stream()
                .map(JourneyConditionEvaluationResponse::from).toList();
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

    /**
     * Two-pass by necessity: {@code onTrueStepIndex}/{@code onFalseStepIndex} (see {@link
     * JourneyStepInput}'s Javadoc) reference OTHER steps in this same request by position, so
     * every step's id must exist before any step referencing another can be built -- pass one
     * pre-generates every id, pass two builds and persists each row resolving its branch target
     * indices against that already-complete id list.
     */
    private void saveSteps(UUID journeyId, List<JourneyStepInput> inputs) {
        List<UUID> ids = inputs.stream().map(input -> UUID.randomUUID()).toList();
        for (int i = 0; i < inputs.size(); i++) {
            JourneyStepInput input = inputs.get(i);
            JourneyStep step = new JourneyStep();
            step.setId(ids.get(i));
            step.setJourneyId(journeyId);
            step.setStepOrder(i);
            step.setStepType(input.stepType());
            step.setPreferredChannel(input.preferredChannel());
            step.setFallbackChannels(input.fallbackChannels() == null || input.fallbackChannels().isEmpty()
                    ? null : objectMapper.writeValueAsString(input.fallbackChannels()));
            step.setWaitMinutes(input.waitMinutes());
            step.setPurpose(input.purpose());
            step.setTargetStage(input.targetStage());
            step.setConditionField(input.conditionField());
            step.setConditionOperator(input.conditionOperator());
            step.setConditionValue(input.conditionValue());
            step.setOnTrueStepId(input.onTrueStepIndex() != null ? ids.get(input.onTrueStepIndex()) : null);
            step.setOnFalseStepId(input.onFalseStepIndex() != null ? ids.get(input.onFalseStepIndex()) : null);
            step.setChannelSelectionMode(input.channelSelectionMode() != null ? input.channelSelectionMode() : ChannelSelectionMode.FIXED);
            step.setActionHint(input.actionHint());
            stepRepository.save(step);
        }
    }

    /**
     * Backend validation (section 45's "backend must validate" requirement) -- a journey must end
     * deterministically, never fall off the end of its step list into the runner's best-effort
     * auto-complete, and a malformed condition graph must be rejected here rather than ever
     * reaching {@link JourneyExecutionRunner} (section 8's "never execute an invalid definition").
     */
    private void validateSteps(List<JourneyStepInput> steps) {
        if (steps == null || steps.isEmpty()) {
            throw new InvalidJourneyDefinitionException("A journey requires at least one step");
        }
        JourneyStepInput last = steps.get(steps.size() - 1);
        if (!TERMINAL_STEP_TYPES.contains(last.stepType())) {
            throw new InvalidJourneyDefinitionException("A journey must end with an END or HUMAN_HANDOFF step");
        }
        for (int i = 0; i < steps.size(); i++) {
            JourneyStepInput step = steps.get(i);
            if (step.stepType() == JourneyStepType.WAIT && (step.waitMinutes() == null || step.waitMinutes() <= 0)) {
                throw new InvalidJourneyDefinitionException("A WAIT step requires a positive waitMinutes value");
            }
            if (step.stepType() == JourneyStepType.SEND_MESSAGE && (step.purpose() == null || step.purpose().isBlank())) {
                throw new InvalidJourneyDefinitionException("A SEND_MESSAGE step requires a purpose");
            }
            validateCondition(step, i, steps.size());
        }
    }

    private void validateCondition(JourneyStepInput step, int index, int stepCount) {
        boolean hasField = step.conditionField() != null;
        boolean hasBranchTarget = step.onTrueStepIndex() != null || step.onFalseStepIndex() != null;
        if (step.stepType() != JourneyStepType.CONDITION) {
            if (hasField || hasBranchTarget) {
                throw new InvalidJourneyDefinitionException("Only a CONDITION step may specify a condition field or branch targets");
            }
            return;
        }
        if (!hasField) {
            if (hasBranchTarget) {
                throw new InvalidJourneyDefinitionException("A branch target requires a condition field and operator");
            }
            return;
        }
        if (step.conditionOperator() == null) {
            throw new InvalidJourneyDefinitionException("A CONDITION step with a condition field requires an operator");
        }
        if (!NO_VALUE_OPERATORS.contains(step.conditionOperator()) && (step.conditionValue() == null || step.conditionValue().isBlank())) {
            throw new InvalidJourneyDefinitionException("Operator " + step.conditionOperator() + " requires a condition value");
        }
        if (step.conditionField() == ConditionField.CHANNEL_AVAILABLE) {
            try {
                ConversationChannel.valueOf(step.conditionValue().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException ex) {
                throw new InvalidJourneyDefinitionException("CHANNEL_AVAILABLE requires conditionValue to name a valid channel");
            }
        }
        if (!hasBranchTarget) {
            throw new InvalidJourneyDefinitionException("A CONDITION step with a condition field requires at least one branch target");
        }
        validateBranchIndex(step.onTrueStepIndex(), index, stepCount);
        validateBranchIndex(step.onFalseStepIndex(), index, stepCount);
    }

    private void validateBranchIndex(Integer branchIndex, int ownIndex, int stepCount) {
        if (branchIndex == null) {
            return;
        }
        if (branchIndex < 0 || branchIndex >= stepCount) {
            throw new InvalidJourneyDefinitionException("Branch target index " + branchIndex + " is out of range");
        }
        if (branchIndex == ownIndex) {
            throw new InvalidJourneyDefinitionException("A CONDITION step cannot branch to itself");
        }
    }

    private void requireSameOrganizationAgent(UUID organizationId, UUID agentId) {
        if (agentRepository.findByIdAndOrganizationId(agentId, organizationId).isEmpty()) {
            throw new InvalidJourneyDefinitionException("The default agent must belong to the same organization");
        }
    }

    private JourneyResponse toResponse(CustomerJourney journey) {
        List<JourneyStep> stepEntities = stepRepository.findByJourneyIdOrderByStepOrderAsc(journey.getId());
        Map<UUID, Integer> stepOrderById = new HashMap<>();
        for (JourneyStep stepEntity : stepEntities) {
            stepOrderById.put(stepEntity.getId(), stepEntity.getStepOrder());
        }
        List<JourneyStepResponse> steps = stepEntities.stream()
                .map(step -> JourneyStepResponse.from(step, deserializeChannels(step.getFallbackChannels()), stepOrderById))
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
