package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerChannelIdentityRepository;
import com.aiagent.platform.customer360.CustomerRepository;
import com.aiagent.platform.instagram.InstagramChatService;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.voice.OutboundCallService;
import com.aiagent.platform.whatsapp.WhatsAppChatService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Proves {@link JourneyExecutionRunner#handleCondition} genuinely branches (section 4/5) rather
 * than passing through unconditionally, that a {@code conditionField == null} CONDITION step
 * preserves Phase Q's exact original passthrough behavior (backward compatibility, section 40),
 * and that a malformed branch target fails the execution rather than silently misbehaving
 * (section 8). {@link JourneyConditionEvaluationRepository} is checked directly to prove the
 * durable evaluation trace (section 44) is actually written.
 */
@SpringBootTest
@Transactional
class JourneyBranchingTest {

    @Autowired
    private JourneyExecutionRunner runner;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private JourneyConditionEvaluationRepository conditionEvaluationRepository;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private CustomerChannelIdentityRepository identityRepository;
    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private WhatsAppChatService whatsAppChatService;
    @MockitoBean
    private InstagramChatService instagramChatService;
    @MockitoBean
    private OutboundCallService outboundCallService;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Branching Test Org " + UUID.randomUUID());
        organization.setSlug("journey-branching-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Branching Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private UUID createCustomerWithWhatsapp(UUID organizationId, boolean withWhatsapp) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();
        if (withWhatsapp) {
            CustomerChannelIdentity identity = new CustomerChannelIdentity();
            identity.setOrganizationId(organizationId);
            identity.setCustomerId(customerId);
            identity.setChannel(ConversationChannel.WHATSAPP);
            identity.setExternalIdentity("1555" + UUID.randomUUID().toString().substring(0, 6));
            identity.setVerified(true);
            identity.setReachable(true);
            identityRepository.saveAndFlush(identity);
        }
        return customerId;
    }

    private UUID createJourney(UUID organizationId, UUID agentId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Branching Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        return journeyRepository.saveAndFlush(journey).getId();
    }

    private UUID createExecution(UUID organizationId, UUID journeyId, UUID agentId, UUID customerId, List<JourneyStepSnapshot> steps) {
        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot(objectMapper.writeValueAsString(steps));
        execution.setCustomerId(customerId);
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.WHATSAPP);
        execution.setPrimaryChannel(ConversationChannel.WHATSAPP);
        execution.setStage(CustomerJourneyStage.NEW);
        execution.setCurrentStepOrder(steps.get(0).stepOrder());
        execution.setStatus(JourneyExecutionStatus.PROCESSING);
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(30));
        return executionRepository.saveAndFlush(execution).getId();
    }

    private JourneyStepSnapshot conditionStep(UUID id, int order, ConditionField field, ConditionOperator operator, String value, UUID onTrue, UUID onFalse) {
        return new JourneyStepSnapshot(id, order, JourneyStepType.CONDITION, null, List.of(), null, null, null, field, operator, value, onTrue, onFalse, null, null);
    }

    private JourneyStepSnapshot endStep(UUID id, int order) {
        return new JourneyStepSnapshot(id, order, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void aConditionStepFollowsTheTrueBranchWhenTheFieldEvaluatesTrue() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithWhatsapp(orgId, true);
        UUID conditionId = UUID.randomUUID();
        UUID trueTargetId = UUID.randomUUID();
        UUID falseTargetId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(
                conditionStep(conditionId, 0, ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, trueTargetId, falseTargetId),
                endStep(trueTargetId, 1),
                endStep(falseTargetId, 2));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getCurrentStepOrder()).isEqualTo(1);
        assertThat(execution.getStatus()).isEqualTo(JourneyExecutionStatus.PENDING);

        List<JourneyConditionEvaluation> evaluations = conditionEvaluationRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(evaluations).hasSize(1);
        assertThat(evaluations.get(0).isResult()).isTrue();
        assertThat(evaluations.get(0).getNextStepId()).isEqualTo(trueTargetId);
    }

    @Test
    void aConditionStepFollowsTheFalseBranchWhenTheFieldEvaluatesFalse() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithWhatsapp(orgId, false);
        UUID conditionId = UUID.randomUUID();
        UUID trueTargetId = UUID.randomUUID();
        UUID falseTargetId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(
                conditionStep(conditionId, 0, ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, trueTargetId, falseTargetId),
                endStep(trueTargetId, 1),
                endStep(falseTargetId, 2));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getCurrentStepOrder()).isEqualTo(2);

        List<JourneyConditionEvaluation> evaluations = conditionEvaluationRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(evaluations.get(0).isResult()).isFalse();
        assertThat(evaluations.get(0).getNextStepId()).isEqualTo(falseTargetId);
    }

    @Test
    void aLegacyConditionStepWithNoFieldPassesThroughToTheNextSequentialStep() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId);
        UUID conditionId = UUID.randomUUID();
        UUID nextId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(
                conditionStep(conditionId, 0, null, null, null, null, null), endStep(nextId, 1));
        UUID executionId = createExecution(orgId, journeyId, agentId, null, steps);

        runner.process(executionId);

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getCurrentStepOrder()).isEqualTo(1);
        assertThat(conditionEvaluationRepository.findByExecutionIdOrderByCreatedAtAsc(executionId)).isEmpty();
    }

    @Test
    void aConditionStepWithAMissingBranchTargetFailsTheExecutionRatherThanMisbehaving() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithWhatsapp(orgId, true);
        UUID journeyId = createJourney(orgId, agentId);
        UUID conditionId = UUID.randomUUID();
        UUID danglingTargetId = UUID.randomUUID(); // never appears as another step's id in this snapshot
        List<JourneyStepSnapshot> steps = List.of(
                conditionStep(conditionId, 0, ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, danglingTargetId, null));
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getStatus()).isEqualTo(JourneyExecutionStatus.FAILED);
        assertThat(execution.getEndedReason()).isEqualTo("CONDITION_BRANCH_TARGET_MISSING");
    }

    @Test
    void aNumericAttemptCountConditionBranchesCorrectlyOnAGreaterThanComparison() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId);
        UUID conditionId = UUID.randomUUID();
        UUID trueTargetId = UUID.randomUUID();
        UUID falseTargetId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(
                conditionStep(conditionId, 0, ConditionField.JOURNEY_ATTEMPT_COUNT, ConditionOperator.GREATER_THAN, "0", trueTargetId, falseTargetId),
                endStep(trueTargetId, 1),
                endStep(falseTargetId, 2));
        UUID executionId = createExecution(orgId, journeyId, agentId, null, steps);
        // attemptCount defaults to 0 on a freshly-created execution -- 0 > 0 is false.

        runner.process(executionId);

        assertThat(executionRepository.findById(executionId).orElseThrow().getCurrentStepOrder()).isEqualTo(2);
    }
}
