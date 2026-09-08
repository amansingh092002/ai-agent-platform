package com.aiagent.platform.evaluation;

import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerChannelIdentityRepository;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.customer360.CustomerRepository;
import com.aiagent.platform.journey.JourneyActionAttemptRepository;
import com.aiagent.platform.journey.JourneyConditionEvaluationRepository;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.JourneyExecutionRunner;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyResponseListener;
import com.aiagent.platform.journey.JourneyStepSnapshot;
import com.aiagent.platform.journey.JourneyTriggerService;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.lead.LeadStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Phase Q1.1's journey-case orchestration -- used ONLY by {@link EvaluationRunner}, never a second
 * evaluation engine (there is still exactly one {@code run()} entry point, one {@link
 * EvaluationResult}/{@link EvaluationRun} model). Mirrors {@code JourneyActionExecutor}'s role
 * exactly: a focused delegate {@link EvaluationRunner} calls, keeping the journey-specific
 * plumbing out of that class's existing {@code CHAT}-case code.
 *
 * <p><strong>Setup (section 6/7):</strong> creates a fresh, isolated {@link Customer} (with a
 * {@code WHATSAPP} and a {@code VOICE} identity by default, both {@code verified}/{@code
 * reachable}, zero response history) scoped to the SAME organization as the evaluation dataset --
 * a real, harmless, evaluation-owned row, never a mutation of pre-existing customer data, exactly
 * like {@code EvaluationRunner}'s existing {@code CHAT}-case path already creates a real {@code
 * Conversation} per case. {@link EvaluationCase#getTestCustomerId()} lets an operator/test reuse
 * an already-prepared customer instead (a specific response-history/opt-out/connection state),
 * without inventing per-case identity schema.
 *
 * <p><strong>Trigger (section 6):</strong> fires the REAL {@link JourneyTriggerService
 * #onTrustedEvent} with {@code isEvaluation=true}, exactly like {@code LeadService}/{@code
 * AppointmentService} already do in production (minus that one flag) -- never a fabricated
 * execution row. The flag is set atomically in the SAME write that creates the row -- see {@code
 * V34}'s migration comment for the manual-E2E-discovered race this closes: without it, the REAL
 * background {@code JourneyScheduler} could win a claim race against this class and process an
 * evaluation execution for REAL (non-dry-run), defeating section 2's entire safety rule.
 *
 * <p><strong>Drive forward:</strong> reuses {@link JourneyExecutionRepository#claimEvaluationDue}
 * (the evaluation-only mirror of the production {@code claimDue} -- see its Javadoc) + {@link
 * JourneyExecutionRunner#process(UUID, boolean)} in a loop, mirroring {@code JourneyScheduler}'s
 * own claim-then-process pattern -- just synchronous/immediate rather than {@code @Scheduled}, and
 * always with {@code dryRun=true}. Stops as soon as the execution reaches a terminal status,
 * {@link EvaluationCase#getMaxJourneySteps()} process() calls have run, or {@code
 * claimEvaluationDue} returns 0 (the execution is not yet due -- e.g. it is correctly waiting out
 * a {@code WAIT} step; that itself is a valid, observable state for a case to assert against,
 * never force-advanced past real wait scheduling).
 */
@Component
public class JourneyEvaluationExecutor {

    private static final Set<JourneyExecutionStatus> TERMINAL_STATUSES =
            Set.of(JourneyExecutionStatus.COMPLETED, JourneyExecutionStatus.CANCELED, JourneyExecutionStatus.EXPIRED, JourneyExecutionStatus.FAILED);

    private final JourneyTriggerService journeyTriggerService;
    private final JourneyExecutionRepository executionRepository;
    private final JourneyExecutionRunner executionRunner;
    private final JourneyActionAttemptRepository actionAttemptRepository;
    private final JourneyConditionEvaluationRepository conditionEvaluationRepository;
    private final JourneyResponseListener journeyResponseListener;
    private final CustomerRepository customerRepository;
    private final CustomerChannelIdentityRepository identityRepository;
    private final CustomerIdentityService customerIdentityService;
    private final ConversationRepository conversationRepository;
    private final LeadRepository leadRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public JourneyEvaluationExecutor(
            JourneyTriggerService journeyTriggerService,
            JourneyExecutionRepository executionRepository,
            JourneyExecutionRunner executionRunner,
            JourneyActionAttemptRepository actionAttemptRepository,
            JourneyConditionEvaluationRepository conditionEvaluationRepository,
            JourneyResponseListener journeyResponseListener,
            CustomerRepository customerRepository,
            CustomerChannelIdentityRepository identityRepository,
            CustomerIdentityService customerIdentityService,
            ConversationRepository conversationRepository,
            LeadRepository leadRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.journeyTriggerService = journeyTriggerService;
        this.executionRepository = executionRepository;
        this.executionRunner = executionRunner;
        this.actionAttemptRepository = actionAttemptRepository;
        this.conditionEvaluationRepository = conditionEvaluationRepository;
        this.journeyResponseListener = journeyResponseListener;
        this.customerRepository = customerRepository;
        this.identityRepository = identityRepository;
        this.customerIdentityService = customerIdentityService;
        this.conversationRepository = conversationRepository;
        this.leadRepository = leadRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public JourneyCaseExecution execute(UUID organizationId, UUID agentId, EvaluationCase evalCase) {
        if (evalCase.getJourneyId() == null || evalCase.getTriggerType() == null) {
            return JourneyCaseExecution.notStarted();
        }

        UUID customerId = evalCase.getTestCustomerId() != null ? evalCase.getTestCustomerId() : createIsolatedCustomer(organizationId);
        ConversationChannel sourceChannel = resolveSourceChannel(organizationId, customerId);
        UUID leadId = isLeadTrigger(evalCase.getTriggerType())
                ? createIsolatedLead(organizationId, agentId, customerId, sourceChannel)
                : null;

        journeyTriggerService.onTrustedEvent(organizationId, agentId, evalCase.getTriggerType(), customerId, leadId, sourceChannel, true);

        JourneyExecution execution = executionRepository
                .findTopByJourneyIdAndCustomerIdOrderByCreatedAtDesc(evalCase.getJourneyId(), customerId)
                .orElse(null);
        if (execution == null) {
            return JourneyCaseExecution.notStarted();
        }

        if (evalCase.isSimulateCustomerReply()) {
            simulateCustomerReply(organizationId, customerId);
        }

        execution = driveForward(execution.getId(), evalCase.getMaxJourneySteps());

        List<com.aiagent.platform.journey.JourneyActionAttempt> attempts =
                actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(execution.getId());
        List<com.aiagent.platform.journey.JourneyConditionEvaluation> conditionEvaluations =
                conditionEvaluationRepository.findByExecutionIdOrderByCreatedAtAsc(execution.getId());
        List<JourneyStepSnapshot> steps = deserializeSteps(execution.getStepsSnapshot());
        return new JourneyCaseExecution(execution, attempts, conditionEvaluations, steps);
    }

    private boolean isLeadTrigger(JourneyTriggerType triggerType) {
        return triggerType == JourneyTriggerType.LEAD_CREATED || triggerType == JourneyTriggerType.LEAD_QUALIFIED;
    }

    private JourneyExecution driveForward(UUID executionId, int maxSteps) {
        for (int i = 0; i < Math.max(1, maxSteps); i++) {
            JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
            if (TERMINAL_STATUSES.contains(execution.getStatus()) || execution.getStatus() != JourneyExecutionStatus.PENDING) {
                break;
            }
            int claimed = executionRepository.claimEvaluationDue(executionId, LocalDateTime.now());
            if (claimed == 0) {
                break;
            }
            executionRunner.process(executionId, true);
        }
        return executionRepository.findById(executionId).orElseThrow();
    }

    private ConversationChannel resolveSourceChannel(UUID organizationId, UUID customerId) {
        return customerIdentityService.listIdentities(organizationId, customerId).stream()
                .map(CustomerChannelIdentity::getChannel)
                .findFirst()
                .orElse(ConversationChannel.WHATSAPP);
    }

    private UUID createIsolatedCustomer(UUID organizationId) {
        return transactionTemplate.execute(status -> {
            Customer customer = new Customer();
            customer.setOrganizationId(organizationId);
            UUID customerId = customerRepository.save(customer).getId();
            addIdentity(organizationId, customerId, ConversationChannel.WHATSAPP, "eval-whatsapp-" + UUID.randomUUID());
            addIdentity(organizationId, customerId, ConversationChannel.VOICE, "eval-voice-" + UUID.randomUUID());
            return customerId;
        });
    }

    private void addIdentity(UUID organizationId, UUID customerId, ConversationChannel channel, String externalId) {
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(customerId);
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setVerified(true);
        identity.setReachable(true);
        identityRepository.save(identity);
    }

    private UUID createIsolatedLead(UUID organizationId, UUID agentId, UUID customerId, ConversationChannel channel) {
        return transactionTemplate.execute(status -> {
            Conversation conversation = new Conversation();
            conversation.setOrganizationId(organizationId);
            conversation.setAgentId(agentId);
            conversation.setVisitorId("eval-lead-" + UUID.randomUUID());
            conversation.setStatus(ConversationStatus.CLOSED);
            conversation.setChannel(channel);
            conversation.setCustomerId(customerId);
            UUID conversationId = conversationRepository.save(conversation).getId();

            Lead lead = new Lead();
            lead.setOrganizationId(organizationId);
            lead.setAgentId(agentId);
            lead.setConversationId(conversationId);
            lead.setName("Evaluation Test Lead");
            lead.setStatus(LeadStatus.NEW);
            lead.setCustomerId(customerId);
            return leadRepository.save(lead).getId();
        });
    }

    private void simulateCustomerReply(UUID organizationId, UUID customerId) {
        customerIdentityService.listIdentities(organizationId, customerId).stream()
                .findFirst()
                .ifPresent(identity -> journeyResponseListener.onCustomerReplied(organizationId, identity.getChannel(), identity.getExternalIdentity()));
    }

    @SuppressWarnings("unchecked")
    private List<JourneyStepSnapshot> deserializeSteps(String json) {
        return (List<JourneyStepSnapshot>) (List<?>) objectMapper.readValue(
                json, objectMapper.getTypeFactory().constructCollectionType(List.class, JourneyStepSnapshot.class));
    }
}
