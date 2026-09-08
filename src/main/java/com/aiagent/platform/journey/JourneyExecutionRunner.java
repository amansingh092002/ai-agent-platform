package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.customer360.CustomerRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Advances exactly ONE already-claimed ({@code PROCESSING}) {@link JourneyExecution} by exactly
 * one step, then persists its next state and returns -- bounded work per invocation, no long-held
 * transaction across a network call (see the phase's own explicit "no long DB transaction across
 * network calls" performance requirement). {@link JourneyScheduler} is the only caller.
 *
 * <p><strong>Channel selection algorithm (section 10):</strong> for a {@code SEND_MESSAGE}/{@code
 * MAKE_CALL} step, the candidate list is {@code [step.preferredChannel() ?? execution.sourceChannel()]}
 * followed by the step's own (same-action-type) fallback channels, evaluated strictly in order via
 * {@link ChannelEntitlementResolver} -- the FIRST {@code AVAILABLE} one wins. If none are
 * eligible, this step's action is recorded as {@code SKIPPED} and the execution advances to the
 * NEXT step, exactly matching section 35's own worked example ("Voice rejected as NOT_SUBSCRIBED
 * -> journey follows its configured fallback" -- which, in this step-sequence model, IS simply
 * "the next step in the journey," see {@link JourneyStep}'s Javadoc for why a per-step fallback
 * list is a same-action-type micro-optimization on top of that, not the primary mechanism).
 *
 * <p><strong>Idempotency (section 30):</strong> before ever dispatching a real {@code
 * SEND_MESSAGE}/{@code MAKE_CALL} action, this class inserts a placeholder {@link
 * JourneyActionAttempt} row via {@link JourneyActionAttemptRepository#insertIfAbsent} -- a real,
 * database-enforced {@code INSERT ... ON CONFLICT DO NOTHING} keyed on {@code (executionId,
 * stepId, attemptNumber)}. Only if that insert actually happens (return value {@code 1}) does
 * this class call {@link JourneyActionExecutor}; a {@code 0} means this exact attempt was already
 * recorded (by this or another worker) and the action must NOT be dispatched again. Combined with
 * {@link JourneyExecutionRepository#claimDue}'s atomic claim (which should already prevent two
 * workers from processing the same execution concurrently), this is defense in depth, not the
 * only guard.
 *
 * <p><strong>Phase Q1 -- real CONDITION branching:</strong> {@link #handleCondition} is the only
 * place execution can jump to a non-sequential {@code stepOrder} -- see that method's Javadoc for
 * the legacy-passthrough fallback that keeps every pre-Q1 journey byte-for-byte unchanged. Every
 * other step type is still a strictly linear advance via {@link #nextStepOrder}.
 *
 * <p><strong>Phase Q1 -- smart channel selection:</strong> a {@code SEND_MESSAGE} step in {@link
 * ChannelSelectionMode#SMART} routes through {@link #handleSmartOutboundStep} instead of the
 * {@code FIXED}-mode loop described above -- it evaluates every candidate (no short-circuit) and
 * lets {@link SmartChannelSelector} rank whichever ones {@link ChannelEntitlementResolver} already
 * marked {@code AVAILABLE}, then dispatches through the exact same {@link JourneyActionExecutor}.
 * {@code MAKE_CALL} is unaffected by selection mode -- {@code VOICE} is always its only candidate.
 *
 * <p><strong>Phase Q1.1 -- evaluation dry-run:</strong> {@link #process(UUID, boolean)} is the
 * SAME method {@link JourneyScheduler} calls for every real production tick (via the {@link
 * #process(UUID)} overload, which simply passes {@code dryRun=false}) -- {@code EvaluationRunner}
 * calls the 2-arg overload directly with {@code dryRun=true} to drive a journey evaluation case
 * through this exact runtime without ever risking a real WhatsApp/Instagram send or a real
 * scheduled call (see {@link JourneyActionExecutor}'s Javadoc for exactly where dry-run mode
 * diverges). Every non-outbound step type (CONDITION, WAIT, UPDATE_STAGE, TRIGGER, HUMAN_HANDOFF,
 * END) has no external side effect and therefore behaves IDENTICALLY regardless of {@code dryRun}
 * -- this is deliberate: an evaluation must exercise the real condition/entitlement/smart-channel
 * logic exactly as production does, only the final outbound push is ever simulated.
 */
@Service
public class JourneyExecutionRunner {

    private static final Logger log = LoggerFactory.getLogger(JourneyExecutionRunner.class);

    private final JourneyExecutionRepository executionRepository;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final JourneyConditionEvaluationRepository conditionEvaluationRepository;
    private final CustomerIdentityService customerIdentityService;
    private final CustomerRepository customerRepository;
    private final ChannelEntitlementResolver entitlementResolver;
    private final ConditionContextBuilder conditionContextBuilder;
    private final ConditionEvaluator conditionEvaluator;
    private final SmartChannelSelector smartChannelSelector;
    private final JourneyActionExecutor actionExecutor;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final int maxTransitions;
    private final int maxAttemptsPerStep;
    private final int retryDelayMinutes;

    public JourneyExecutionRunner(
            JourneyExecutionRepository executionRepository,
            JourneyActionAttemptRepository actionAttemptRepository,
            JourneyConditionEvaluationRepository conditionEvaluationRepository,
            CustomerIdentityService customerIdentityService,
            CustomerRepository customerRepository,
            ChannelEntitlementResolver entitlementResolver,
            ConditionContextBuilder conditionContextBuilder,
            ConditionEvaluator conditionEvaluator,
            SmartChannelSelector smartChannelSelector,
            JourneyActionExecutor actionExecutor,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${app.journey.max-transitions:50}") int maxTransitions,
            @Value("${app.journey.max-attempts-per-step:3}") int maxAttemptsPerStep,
            @Value("${app.journey.retry-delay-minutes:60}") int retryDelayMinutes) {
        this.executionRepository = executionRepository;
        this.actionAttemptRepository = actionAttemptRepository;
        this.conditionEvaluationRepository = conditionEvaluationRepository;
        this.customerIdentityService = customerIdentityService;
        this.customerRepository = customerRepository;
        this.entitlementResolver = entitlementResolver;
        this.conditionContextBuilder = conditionContextBuilder;
        this.conditionEvaluator = conditionEvaluator;
        this.smartChannelSelector = smartChannelSelector;
        this.actionExecutor = actionExecutor;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxTransitions = maxTransitions;
        this.maxAttemptsPerStep = maxAttemptsPerStep;
        this.retryDelayMinutes = retryDelayMinutes;
    }

    public void process(UUID executionId) {
        process(executionId, false);
    }

    public void process(UUID executionId, boolean dryRun) {
        JourneyExecution execution = transactionTemplate.execute(status -> executionRepository.findById(executionId).orElse(null));
        if (execution == null || execution.getStatus() != JourneyExecutionStatus.PROCESSING) {
            return;
        }

        if (LocalDateTime.now().isAfter(execution.getExpiresAt())) {
            finish(execution, JourneyExecutionStatus.EXPIRED, "JOURNEY_DURATION_EXCEEDED");
            return;
        }
        if (execution.getTransitionCount() >= maxTransitions) {
            log.warn("Journey execution exceeded max transitions executionId={} transitions={}", execution.getId(), execution.getTransitionCount());
            finish(execution, JourneyExecutionStatus.FAILED, "MAX_TRANSITIONS_EXCEEDED");
            return;
        }

        List<JourneyStepSnapshot> steps = deserializeSteps(execution.getStepsSnapshot());
        Optional<JourneyStepSnapshot> maybeStep = steps.stream().filter(s -> s.stepOrder() == execution.getCurrentStepOrder()).findFirst();
        if (maybeStep.isEmpty()) {
            finish(execution, JourneyExecutionStatus.COMPLETED, "NO_MORE_STEPS");
            return;
        }
        JourneyStepSnapshot step = maybeStep.get();

        try {
            switch (step.stepType()) {
                case TRIGGER -> advance(execution, steps);
                case CONDITION -> handleCondition(execution, steps, step);
                case WAIT -> waitStep(execution, steps, step);
                case UPDATE_STAGE -> {
                    if (step.targetStage() != null) {
                        execution.setStage(step.targetStage());
                    }
                    advance(execution, steps);
                }
                case SEND_MESSAGE -> handleOutboundStep(execution, steps, step, true, dryRun);
                case MAKE_CALL -> handleOutboundStep(execution, steps, step, false, dryRun);
                case HUMAN_HANDOFF -> finish(execution, JourneyExecutionStatus.COMPLETED, "HUMAN_HANDOFF");
                case END -> finish(execution, JourneyExecutionStatus.COMPLETED, "JOURNEY_COMPLETED");
            }
        } catch (RuntimeException ex) {
            log.error("Unexpected failure processing journey execution executionId={} step={}", execution.getId(), step.stepOrder(), ex);
            finish(execution, JourneyExecutionStatus.FAILED, "UNEXPECTED_ERROR");
        }
    }

    private void waitStep(JourneyExecution execution, List<JourneyStepSnapshot> steps, JourneyStepSnapshot step) {
        int waitMinutes = step.waitMinutes() == null ? 0 : step.waitMinutes();
        persist(execution, exec -> {
            exec.setCurrentStepOrder(nextStepOrder(steps, step.stepOrder()));
            exec.setTransitionCount(exec.getTransitionCount() + 1);
            exec.setStatus(JourneyExecutionStatus.PENDING);
            exec.setNextRunAt(LocalDateTime.now().plusMinutes(waitMinutes));
        });
    }

    /**
     * A {@code CONDITION} step with {@code conditionField == null} is a legacy, pre-Q1 passthrough
     * step (Phase Q's original behavior) -- preserved verbatim for backward compatibility so no
     * existing journey's behavior changes. A step that actually names a field is evaluated via
     * {@link ConditionContextBuilder}/{@link ConditionEvaluator} and jumps directly to the
     * resolved branch target's {@code stepOrder} (not necessarily the next sequential one -- see
     * this class's own Javadoc for why every other step type stays a linear advance).
     */
    private void handleCondition(JourneyExecution execution, List<JourneyStepSnapshot> steps, JourneyStepSnapshot step) {
        if (step.conditionField() == null) {
            advance(execution, steps);
            return;
        }

        ConditionContext context = conditionContextBuilder.build(execution, step);
        boolean result = conditionEvaluator.evaluate(step.conditionField(), step.conditionOperator(), step.conditionValue(), context);
        UUID nextStepId = result ? step.onTrueStepId() : step.onFalseStepId();

        log.info(
                "Journey condition evaluated executionId={} stepId={} field={} operator={} value={} result={} nextStepId={}",
                execution.getId(), step.id(), step.conditionField(), step.conditionOperator(), step.conditionValue(), result, nextStepId);
        recordConditionEvaluation(execution, step, result, nextStepId);

        if (nextStepId == null) {
            advance(execution, steps);
            return;
        }
        Optional<JourneyStepSnapshot> target = steps.stream().filter(s -> s.id().equals(nextStepId)).findFirst();
        if (target.isEmpty()) {
            log.error("Journey condition branch target not found in snapshot executionId={} stepId={} nextStepId={}", execution.getId(), step.id(), nextStepId);
            finish(execution, JourneyExecutionStatus.FAILED, "CONDITION_BRANCH_TARGET_MISSING");
            return;
        }
        persist(execution, exec -> {
            exec.setCurrentStepOrder(target.get().stepOrder());
            exec.setTransitionCount(exec.getTransitionCount() + 1);
            exec.setStatus(JourneyExecutionStatus.PENDING);
            exec.setNextRunAt(LocalDateTime.now());
        });
    }

    private void recordConditionEvaluation(JourneyExecution execution, JourneyStepSnapshot step, boolean result, UUID nextStepId) {
        transactionTemplate.executeWithoutResult(status -> {
            JourneyConditionEvaluation record = new JourneyConditionEvaluation();
            record.setOrganizationId(execution.getOrganizationId());
            record.setExecutionId(execution.getId());
            record.setStepId(step.id());
            record.setConditionField(step.conditionField());
            record.setConditionOperator(step.conditionOperator());
            record.setConditionValue(step.conditionValue());
            record.setResult(result);
            record.setNextStepId(nextStepId);
            conditionEvaluationRepository.save(record);
        });
    }

    private void handleOutboundStep(JourneyExecution execution, List<JourneyStepSnapshot> steps, JourneyStepSnapshot step, boolean isSendMessage, boolean dryRun) {
        if (isSendMessage && step.channelSelectionMode() == ChannelSelectionMode.SMART) {
            handleSmartOutboundStep(execution, steps, step, dryRun);
            return;
        }

        List<ConversationChannel> candidates = candidateChannels(execution, step, isSendMessage);
        ChannelAvailabilityDecision firstDecision = null;
        ConversationChannel selected = null;
        CustomerChannelIdentity selectedIdentity = null;

        for (ConversationChannel candidate : candidates) {
            CustomerChannelIdentity identity = resolveIdentity(execution, candidate);
            ChannelAvailabilityDecision decision = entitlementResolver.resolve(execution.getOrganizationId(), execution.getAgentId(), candidate, identity);
            if (firstDecision == null) {
                firstDecision = decision;
            }
            if (decision.isAvailable()) {
                selected = candidate;
                selectedIdentity = identity;
                break;
            }
        }

        int attemptNumber = execution.getAttemptCount() + 1;
        boolean fallbackAttempted = candidates.size() > 1;

        if (selected == null) {
            recordAttempt(execution, step, attemptNumber, candidates.get(0), null, firstDecision, fallbackAttempted, JourneyActionOutcome.SKIPPED);
            advance(execution, steps);
            return;
        }

        int claimed = actionAttemptRepository.insertIfAbsent(
                execution.getOrganizationId(), execution.getId(), step.id(), attemptNumber, selected.name(), LocalDateTime.now());
        if (claimed == 0) {
            log.warn("Journey action attempt already claimed by another worker executionId={} stepId={} attempt={}", execution.getId(), step.id(), attemptNumber);
            return;
        }

        JourneyActionOutcome outcome = isSendMessage
                ? actionExecutor.executeSendMessage(execution.getOrganizationId(), execution.getAgentId(), selected, selectedIdentity.getExternalIdentity(), step.purpose(), dryRun)
                : actionExecutor.executeMakeCall(execution.getOrganizationId(), execution.getAgentId(), selectedIdentity.getExternalIdentity(), execution.getLeadId(), dryRun);

        updateAttempt(execution.getId(), step.id(), attemptNumber, selected, fallbackAttempted, outcome, null);
        if (isSendMessage && outcome == JourneyActionOutcome.SUCCESS) {
            customerIdentityService.recordMessageSent(execution.getOrganizationId(), selected, selectedIdentity.getExternalIdentity());
        }

        advanceAfterOutboundAttempt(execution, steps, step, attemptNumber, outcome);
    }

    /**
     * {@code SMART} mode's outbound handling (section 21/39): unlike {@code FIXED} mode's
     * short-circuit-on-first-available loop, EVERY candidate is resolved so {@link
     * SmartChannelSelector} can rank the full set of already-eligible channels -- entitlement is
     * still checked exactly once per candidate via the same {@link ChannelEntitlementResolver},
     * so an ineligible channel can never reach the selector at all.
     */
    private void handleSmartOutboundStep(JourneyExecution execution, List<JourneyStepSnapshot> steps, JourneyStepSnapshot step, boolean dryRun) {
        List<ConversationChannel> allCandidates = smartCandidateChannels(step);
        Map<ConversationChannel, CustomerChannelIdentity> identitiesByChannel = new LinkedHashMap<>();
        Map<ConversationChannel, ChannelAvailabilityDecision> decisionsByChannel = new LinkedHashMap<>();
        List<ConversationChannel> eligible = new ArrayList<>();

        for (ConversationChannel candidate : allCandidates) {
            CustomerChannelIdentity identity = resolveIdentity(execution, candidate);
            ChannelAvailabilityDecision decision = entitlementResolver.resolve(execution.getOrganizationId(), execution.getAgentId(), candidate, identity);
            decisionsByChannel.put(candidate, decision);
            if (identity != null) {
                identitiesByChannel.put(candidate, identity);
            }
            if (decision.isAvailable()) {
                eligible.add(candidate);
            }
        }

        int attemptNumber = execution.getAttemptCount() + 1;
        boolean fallbackAttempted = allCandidates.size() > 1;

        if (eligible.isEmpty()) {
            recordAttempt(execution, step, attemptNumber, allCandidates.get(0), null, decisionsByChannel.get(allCandidates.get(0)), fallbackAttempted, JourneyActionOutcome.SKIPPED);
            advance(execution, steps);
            return;
        }

        SmartChannelSelection selection = smartChannelSelector.select(
                eligible, identitiesByChannel, execution.getSourceChannel(), resolveCustomerPreferredChannel(execution), step.actionHint());
        ConversationChannel selected = selection.selectedChannel();
        CustomerChannelIdentity selectedIdentity = identitiesByChannel.get(selected);

        int claimed = actionAttemptRepository.insertIfAbsent(
                execution.getOrganizationId(), execution.getId(), step.id(), attemptNumber, selected.name(), LocalDateTime.now());
        if (claimed == 0) {
            log.warn("Journey action attempt already claimed by another worker executionId={} stepId={} attempt={}", execution.getId(), step.id(), attemptNumber);
            return;
        }

        JourneyActionOutcome outcome =
                actionExecutor.executeSendMessage(execution.getOrganizationId(), execution.getAgentId(), selected, selectedIdentity.getExternalIdentity(), step.purpose(), dryRun);

        updateAttempt(execution.getId(), step.id(), attemptNumber, selected, fallbackAttempted, outcome, selection.reason());
        if (outcome == JourneyActionOutcome.SUCCESS) {
            customerIdentityService.recordMessageSent(execution.getOrganizationId(), selected, selectedIdentity.getExternalIdentity());
        }

        advanceAfterOutboundAttempt(execution, steps, step, attemptNumber, outcome);
    }

    private void advanceAfterOutboundAttempt(
            JourneyExecution execution, List<JourneyStepSnapshot> steps, JourneyStepSnapshot step, int attemptNumber, JourneyActionOutcome outcome) {
        if (outcome == JourneyActionOutcome.SUCCESS) {
            persist(execution, exec -> {
                exec.setAttemptCount(0);
                exec.setCurrentStepOrder(nextStepOrder(steps, step.stepOrder()));
                exec.setTransitionCount(exec.getTransitionCount() + 1);
                exec.setStatus(JourneyExecutionStatus.PENDING);
                exec.setNextRunAt(LocalDateTime.now());
            });
            return;
        }

        if (attemptNumber < maxAttemptsPerStep) {
            persist(execution, exec -> {
                exec.setAttemptCount(attemptNumber);
                exec.setStatus(JourneyExecutionStatus.PENDING);
                exec.setNextRunAt(LocalDateTime.now().plusMinutes(retryDelayMinutes));
            });
        } else {
            persist(execution, exec -> {
                exec.setAttemptCount(0);
                exec.setCurrentStepOrder(nextStepOrder(steps, step.stepOrder()));
                exec.setTransitionCount(exec.getTransitionCount() + 1);
                exec.setStatus(JourneyExecutionStatus.PENDING);
                exec.setNextRunAt(LocalDateTime.now());
            });
        }
    }

    private CustomerChannelIdentity resolveIdentity(JourneyExecution execution, ConversationChannel channel) {
        if (execution.getCustomerId() == null) {
            return null;
        }
        return customerIdentityService.listIdentities(execution.getOrganizationId(), execution.getCustomerId()).stream()
                .filter(i -> i.getChannel() == channel)
                .findFirst()
                .orElse(null);
    }

    private ConversationChannel resolveCustomerPreferredChannel(JourneyExecution execution) {
        if (execution.getCustomerId() == null) {
            return null;
        }
        return customerRepository.findByIdAndOrganizationId(execution.getCustomerId(), execution.getOrganizationId())
                .map(Customer::getPreferredChannel)
                .orElse(null);
    }

    /** {@code SMART} mode reinterprets {@code step.fallbackChannels()} as the "allowed channels" checkbox set (section 42) rather than an ordered fallback chain; empty means "consider every {@code SEND_MESSAGE}-capable channel." */
    private List<ConversationChannel> smartCandidateChannels(JourneyStepSnapshot step) {
        List<ConversationChannel> textCapable = List.of(ConversationChannel.WHATSAPP, ConversationChannel.INSTAGRAM);
        if (step.fallbackChannels() == null || step.fallbackChannels().isEmpty()) {
            return textCapable;
        }
        List<ConversationChannel> allowed = step.fallbackChannels().stream().distinct().filter(textCapable::contains).toList();
        return allowed.isEmpty() ? textCapable : allowed;
    }

    /** {@code SEND_MESSAGE} may only use text-capable channels ({@code WHATSAPP}/{@code INSTAGRAM}); {@code MAKE_CALL} only ever targets {@code VOICE} -- a fallback list is meaningless for a single-channel action type and is therefore ignored there. */
    private List<ConversationChannel> candidateChannels(JourneyExecution execution, JourneyStepSnapshot step, boolean isSendMessage) {
        if (!isSendMessage) {
            return List.of(ConversationChannel.VOICE);
        }
        ConversationChannel preferred = step.preferredChannel() != null ? step.preferredChannel() : execution.getSourceChannel();
        List<ConversationChannel> candidates = new ArrayList<>();
        candidates.add(preferred);
        if (step.fallbackChannels() != null) {
            for (ConversationChannel fallback : step.fallbackChannels()) {
                if ((fallback == ConversationChannel.WHATSAPP || fallback == ConversationChannel.INSTAGRAM) && !candidates.contains(fallback)) {
                    candidates.add(fallback);
                }
            }
        }
        return candidates;
    }

    private void recordAttempt(
            JourneyExecution execution, JourneyStepSnapshot step, int attemptNumber, ConversationChannel requested,
            ConversationChannel selected, ChannelAvailabilityDecision decision, boolean fallbackAttempted, JourneyActionOutcome outcome) {
        int inserted = actionAttemptRepository.insertIfAbsent(
                execution.getOrganizationId(), execution.getId(), step.id(), attemptNumber, requested.name(), LocalDateTime.now());
        if (inserted == 1) {
            updateAttemptFull(execution.getId(), step.id(), attemptNumber, selected, decision, fallbackAttempted, outcome, null);
        }
    }

    private void updateAttempt(
            UUID executionId, UUID stepId, int attemptNumber, ConversationChannel selected, boolean fallbackAttempted, JourneyActionOutcome outcome, String selectionReason) {
        updateAttemptFull(executionId, stepId, attemptNumber, selected, ChannelAvailabilityDecision.available(selected), fallbackAttempted, outcome, selectionReason);
    }

    private void updateAttemptFull(
            UUID executionId, UUID stepId, int attemptNumber, ConversationChannel selected,
            ChannelAvailabilityDecision decision, boolean fallbackAttempted, JourneyActionOutcome outcome, String selectionReason) {
        transactionTemplate.executeWithoutResult(status -> actionAttemptRepository
                .findByExecutionIdAndStepIdAndAttemptNumber(executionId, stepId, attemptNumber)
                .ifPresent(attempt -> {
                    attempt.setSelectedChannel(selected);
                    attempt.setDecision(decision.action());
                    attempt.setReasonCode(decision.reasonCode());
                    attempt.setFallbackAttempted(fallbackAttempted);
                    attempt.setOutcome(outcome);
                    attempt.setSelectionReason(selectionReason);
                    actionAttemptRepository.save(attempt);
                }));
    }

    private void advance(JourneyExecution execution, List<JourneyStepSnapshot> steps) {
        persist(execution, exec -> {
            exec.setCurrentStepOrder(nextStepOrder(steps, exec.getCurrentStepOrder()));
            exec.setTransitionCount(exec.getTransitionCount() + 1);
            exec.setStatus(JourneyExecutionStatus.PENDING);
            exec.setNextRunAt(LocalDateTime.now());
        });
    }

    private void finish(JourneyExecution execution, JourneyExecutionStatus status, String reason) {
        persist(execution, exec -> {
            exec.setStatus(status);
            exec.setEndedReason(reason);
            exec.setNextRunAt(null);
        });
    }

    private int nextStepOrder(List<JourneyStepSnapshot> steps, int currentOrder) {
        return steps.stream().map(JourneyStepSnapshot::stepOrder).filter(order -> order > currentOrder).min(Integer::compareTo).orElse(Integer.MAX_VALUE);
    }

    private void persist(JourneyExecution execution, java.util.function.Consumer<JourneyExecution> mutation) {
        transactionTemplate.executeWithoutResult(status -> executionRepository.findById(execution.getId()).ifPresent(exec -> {
            mutation.accept(exec);
            executionRepository.save(exec);
        }));
    }

    @SuppressWarnings("unchecked")
    private List<JourneyStepSnapshot> deserializeSteps(String json) {
        return (List<JourneyStepSnapshot>) (List<?>) objectMapper.readValue(
                json, objectMapper.getTypeFactory().constructCollectionType(List.class, JourneyStepSnapshot.class));
    }
}
