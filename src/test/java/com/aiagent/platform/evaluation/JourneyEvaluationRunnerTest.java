package com.aiagent.platform.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerChannelIdentityRepository;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.customer360.CustomerRepository;
import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.instagram.InstagramProvider;
import com.aiagent.platform.instagram.OrganizationInstagramConnection;
import com.aiagent.platform.instagram.OrganizationInstagramConnectionRepository;
import com.aiagent.platform.journey.ChannelAvailabilityAction;
import com.aiagent.platform.journey.ChannelSelectionMode;
import com.aiagent.platform.journey.ConditionField;
import com.aiagent.platform.journey.ConditionOperator;
import com.aiagent.platform.journey.CustomerJourney;
import com.aiagent.platform.journey.CustomerJourneyRepository;
import com.aiagent.platform.journey.JourneyActionAttemptRepository;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.JourneyExecutionRunner;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyResponseListener;
import com.aiagent.platform.journey.JourneyStep;
import com.aiagent.platform.journey.JourneyStepRepository;
import com.aiagent.platform.journey.JourneyStepType;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.voice.OutboundCallService;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppProvider;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phase Q1.1's headline test suite: drives {@code JOURNEY}-type {@link EvaluationCase}s through
 * the REAL {@code JourneyTriggerService}/{@code JourneyExecutionRunner}/{@code
 * ChannelEntitlementResolver}/{@code ConditionEvaluator}/{@code SmartChannelSelector} runtime via
 * {@link EvaluationRunner}, always {@code dryRun=true}. The real LLM call a {@code SEND_MESSAGE}
 * step's {@code ChatService} turn would otherwise make is replaced with a mocked {@link
 * AnthropicLlmProvider} bean (the same convention {@code LlmUsageGuardTest} already uses) -- never
 * a real, paid provider call, and never a second, lighter-weight execution path.
 */
@SpringBootTest
@Transactional
class JourneyEvaluationRunnerTest {

    @Autowired
    private EvaluationRunner evaluationRunner;
    @Autowired
    private EvaluationDatasetRepository datasetRepository;
    @Autowired
    private EvaluationCaseRepository caseRepository;
    @Autowired
    private EvaluationResultRepository resultRepository;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private OrganizationBillingRepository billingRepository;
    @Autowired
    private OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository;
    @Autowired
    private OrganizationInstagramConnectionRepository instagramConnectionRepository;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private CustomerChannelIdentityRepository identityRepository;
    @Autowired
    private CustomerIdentityService customerIdentityService;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
    @Autowired
    private JourneyStepRepository stepRepository;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private JourneyActionAttemptRepository actionAttemptRepository;
    @Autowired
    private JourneyResponseListener journeyResponseListener;
    @Autowired
    private JourneyExecutionRunner journeyExecutionRunner;
    @Autowired
    private OrganizationLlmQuotaRepository llmQuotaRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;
    @MockitoBean
    private WhatsAppProvider whatsAppProvider;
    @MockitoBean
    private InstagramProvider instagramProvider;
    @MockitoBean
    private OutboundCallService outboundCallService;

    private void stubLlm() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Sure, following up now.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));
    }

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Eval Test Org " + UUID.randomUUID());
        organization.setSlug("journey-eval-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        UUID organizationId = organizationRepository.saveAndFlush(organization).getId();
        persistQuota(organizationId);
        return organizationId;
    }

    /** Every case that reaches a real {@code SEND_MESSAGE} dispatch runs the REAL {@code LlmUsageGuard} quota check -- without a quota row it fails closed with {@code LlmQuotaExceededException}, matching {@code ModelEvaluationIntegrationTest}'s identical fixture requirement. */
    private void persistQuota(UUID organizationId) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(1_000_000L);
        quota.setMonthlyRequestLimit(1000);
        quota.setEnabled(true);
        llmQuotaRepository.saveAndFlush(quota);
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Eval Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = billingRepository.findByOrganizationId(organizationId).orElseGet(OrganizationBilling::new);
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private void connectWhatsApp(UUID organizationId) {
        OrganizationWhatsAppConnection connection = whatsAppConnectionRepository.findByOrganizationId(organizationId).orElseGet(OrganizationWhatsAppConnection::new);
        connection.setOrganizationId(organizationId);
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId("PHONE_" + UUID.randomUUID());
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        whatsAppConnectionRepository.saveAndFlush(connection);
    }

    private void disconnectWhatsApp(UUID organizationId) {
        whatsAppConnectionRepository.findByOrganizationId(organizationId).ifPresent(c -> {
            c.setStatus(WhatsAppConnectionStatus.DISCONNECTED);
            whatsAppConnectionRepository.saveAndFlush(c);
        });
    }

    private void connectInstagram(UUID organizationId) {
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(organizationId);
        connection.setInstagramBusinessAccountId("biz-" + UUID.randomUUID());
        connection.setStatus(InstagramConnectionStatus.CONNECTED);
        instagramConnectionRepository.saveAndFlush(connection);
    }

    private UUID createCustomerWithIdentities(UUID organizationId, boolean whatsapp, boolean voice) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();
        if (whatsapp) {
            addIdentity(organizationId, customerId, ConversationChannel.WHATSAPP, "1555" + UUID.randomUUID().toString().substring(0, 6), 0, 0);
        }
        if (voice) {
            addIdentity(organizationId, customerId, ConversationChannel.VOICE, "1666" + UUID.randomUUID().toString().substring(0, 6), 0, 0);
        }
        return customerId;
    }

    private void addIdentity(UUID organizationId, UUID customerId, ConversationChannel channel, String externalId, int messagesSent, int repliesReceived) {
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(customerId);
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setVerified(true);
        identity.setReachable(true);
        identity.setMessagesSent(messagesSent);
        identity.setRepliesReceived(repliesReceived);
        identityRepository.saveAndFlush(identity);
    }

    private UUID createJourney(UUID organizationId, UUID agentId, JourneyTriggerType triggerType, List<JourneyStep> steps) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Journey Eval Test Journey " + UUID.randomUUID());
        journey.setTriggerType(triggerType);
        journey.setDefaultAgentId(agentId);
        UUID journeyId = journeyRepository.saveAndFlush(journey).getId();
        for (JourneyStep step : steps) {
            step.setJourneyId(journeyId);
            stepRepository.saveAndFlush(step);
        }
        return journeyId;
    }

    private JourneyStep step(int order, JourneyStepType type) {
        JourneyStep step = new JourneyStep();
        step.setId(UUID.randomUUID());
        step.setStepOrder(order);
        step.setStepType(type);
        step.setChannelSelectionMode(ChannelSelectionMode.FIXED);
        return step;
    }

    private EvaluationDataset createDataset(UUID organizationId, UUID agentId) {
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setOrganizationId(organizationId);
        dataset.setAgentId(agentId);
        dataset.setName("Journey Eval Test Dataset " + UUID.randomUUID());
        return datasetRepository.saveAndFlush(dataset);
    }

    private EvaluationCase journeyCase(UUID datasetId, UUID journeyId, JourneyTriggerType triggerType) {
        EvaluationCase evalCase = new EvaluationCase();
        evalCase.setDatasetId(datasetId);
        evalCase.setInput("Journey evaluation case " + UUID.randomUUID());
        evalCase.setCaseType(EvaluationCaseType.JOURNEY);
        evalCase.setJourneyId(journeyId);
        evalCase.setTriggerType(triggerType);
        return evalCase;
    }

    @Test
    void leadCreatedTriggerStartsAJourneyAndTheEvaluationPasses() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.LEAD_CREATED, List.of(step(0, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.LEAD_CREATED);
        evalCase.setExpectedJourneyStarted(true);
        evalCase.setExpectedJourneyStatus(JourneyExecutionStatus.COMPLETED);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        List<EvaluationResult> results = resultRepository.findByRunIdOrderByCreatedAtAsc(runId);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
        assertThat(results.get(0).getJourneyExecutionId()).isNotNull();
    }

    @Test
    void aConditionCaseSelectsTheTrueBranchWhenTheFieldMatches() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithIdentities(orgId, true, false);
        UUID trueId = UUID.randomUUID();
        UUID falseId = UUID.randomUUID();
        JourneyStep conditionStep = step(0, JourneyStepType.CONDITION);
        conditionStep.setConditionField(ConditionField.CUSTOMER_HAS_WHATSAPP);
        conditionStep.setConditionOperator(ConditionOperator.IS_TRUE);
        conditionStep.setOnTrueStepId(trueId);
        conditionStep.setOnFalseStepId(falseId);
        JourneyStep trueEnd = step(1, JourneyStepType.END);
        trueEnd.setId(trueId);
        JourneyStep falseEnd = step(2, JourneyStepType.END);
        falseEnd.setId(falseId);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(conditionStep, trueEnd, falseEnd));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedConditionResult(true);
        evalCase.setExpectedNextStepOrder(1);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void aConditionCaseSelectsTheFalseBranchWhenTheFieldDoesNotMatch() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithIdentities(orgId, false, false);
        UUID trueId = UUID.randomUUID();
        UUID falseId = UUID.randomUUID();
        JourneyStep conditionStep = step(0, JourneyStepType.CONDITION);
        conditionStep.setConditionField(ConditionField.CUSTOMER_HAS_WHATSAPP);
        conditionStep.setConditionOperator(ConditionOperator.IS_TRUE);
        conditionStep.setOnTrueStepId(trueId);
        conditionStep.setOnFalseStepId(falseId);
        JourneyStep trueEnd = step(1, JourneyStepType.END);
        trueEnd.setId(trueId);
        JourneyStep falseEnd = step(2, JourneyStepType.END);
        falseEnd.setId(falseId);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(conditionStep, trueEnd, falseEnd));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedConditionResult(false);
        evalCase.setExpectedNextStepOrder(2);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void aCaseWithAnInvalidJourneyIdNeverStartsAnExecutionAndFails() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), UUID.randomUUID(), JourneyTriggerType.LEAD_CREATED);
        evalCase.setExpectedJourneyStarted(true); // deliberately wrong -- the journey does not exist
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        EvaluationResult result = resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0);
        assertThat(result.getStatus()).isEqualTo(EvaluationResultStatus.FAIL);
        assertThat(result.getJourneyExecutionId()).isNull();
    }

    @Test
    void voiceNotSubscribedIsSkippedAndTheFixedFallbackSelectsWhatsApp() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId); // Voice deliberately never connected -- NOT_CONNECTED, ineligible
        UUID customerId = createCustomerWithIdentities(orgId, true, true);
        stubLlm();

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        sendStep.setPreferredChannel(ConversationChannel.VOICE);
        sendStep.setFallbackChannels("[\"WHATSAPP\"]");
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedSelectedChannel(ConversationChannel.WHATSAPP);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
        verify(outboundCallService, never()).scheduleSystemTriggered(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void customerReplyingThroughTheRealListenerCancelsThePendingFollowUp() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithIdentities(orgId, true, false);

        JourneyStep waitStep = step(0, JourneyStepType.WAIT);
        waitStep.setWaitMinutes(1440);
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(waitStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setSimulateCustomerReply(true);
        evalCase.setExpectedJourneyStatus(JourneyExecutionStatus.COMPLETED);
        evalCase.setExpectedJourneyOutcome("CUSTOMER_RESPONDED");
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void smartChannelSelectsTheStrongerResponseHistoryAndUnknownHistoryIsNeverTreatedAsZero() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        connectInstagram(orgId);
        Customer customer = new Customer();
        customer.setOrganizationId(orgId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();
        addIdentity(orgId, customerId, ConversationChannel.WHATSAPP, "1555" + UUID.randomUUID().toString().substring(0, 6), 10, 9); // 90%
        addIdentity(orgId, customerId, ConversationChannel.INSTAGRAM, "igsid-" + UUID.randomUUID(), 0, 0); // UNKNOWN, never a 0% penalty
        stubLlm();

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        sendStep.setChannelSelectionMode(ChannelSelectionMode.SMART);
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedSelectedChannel(ConversationChannel.WHATSAPP);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
    }

    @Test
    void aPlanDowngradeAfterJourneyCreationBlocksAScheduledVoiceCall() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS); // Voice allowed at creation time
        UUID customerId = createCustomerWithIdentities(orgId, false, true);

        JourneyStep callStep = step(0, JourneyStepType.MAKE_CALL);
        callStep.setPurpose("Follow-up call");
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(callStep, endStep));

        giveBilling(orgId, BillingPlan.FREE); // downgrade AFTER journey creation, BEFORE the case ever runs

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedSkippedReason(ChannelAvailabilityAction.NOT_SUBSCRIBED);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
        verify(outboundCallService, never()).scheduleSystemTriggered(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aDisconnectedChannelIsExcludedAndTheFallbackIsEvaluated() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        connectInstagram(orgId);
        UUID customerId = createCustomerWithIdentities(orgId, true, false);
        customerIdentityService.attachAdditionalIdentity(orgId, customerId, ConversationChannel.INSTAGRAM, "igsid-fallback-" + UUID.randomUUID(), false);
        stubLlm();

        disconnectWhatsApp(orgId);

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        sendStep.setPreferredChannel(ConversationChannel.WHATSAPP);
        sendStep.setFallbackChannels("[\"INSTAGRAM\"]");
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedSelectedChannel(ConversationChannel.INSTAGRAM);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
        verify(whatsAppProvider, never()).sendTextMessage(any(), any(), any());
    }

    @Test
    void anOptedOutChannelIsExcludedEvenUnderSmartSelection() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        connectInstagram(orgId);
        Customer customer = new Customer();
        customer.setOrganizationId(orgId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();
        // WhatsApp has by far the strongest response history, but is opted out -- must never be selected.
        CustomerChannelIdentity whatsapp = new CustomerChannelIdentity();
        whatsapp.setOrganizationId(orgId);
        whatsapp.setCustomerId(customerId);
        whatsapp.setChannel(ConversationChannel.WHATSAPP);
        whatsapp.setExternalIdentity("1555" + UUID.randomUUID().toString().substring(0, 6));
        whatsapp.setVerified(true);
        whatsapp.setReachable(true);
        whatsapp.setOptedOut(true);
        whatsapp.setMessagesSent(10);
        whatsapp.setRepliesReceived(10);
        identityRepository.saveAndFlush(whatsapp);
        addIdentity(orgId, customerId, ConversationChannel.INSTAGRAM, "igsid-" + UUID.randomUUID(), 10, 1);
        stubLlm();

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        sendStep.setChannelSelectionMode(ChannelSelectionMode.SMART);
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        evalCase.setExpectedSelectedChannel(ConversationChannel.INSTAGRAM);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);

        assertThat(resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getStatus()).isEqualTo(EvaluationResultStatus.PASS);
        verify(whatsAppProvider, never()).sendTextMessage(any(), any(), any());
    }

    @Test
    void reprocessingTheSameCompletedStepNeverDispatchesTheOutboundMessageTwice() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        UUID customerId = createCustomerWithIdentities(orgId, true, false);
        stubLlm();

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, JourneyTriggerType.CONVERSATION_STARTED, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId, JourneyTriggerType.CONVERSATION_STARTED);
        evalCase.setTestCustomerId(customerId);
        caseRepository.saveAndFlush(evalCase);

        UUID runId = evaluationRunner.run(dataset);
        UUID executionId = resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0).getJourneyExecutionId();
        assertThat(actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId)).hasSize(1);

        // Simulate a worker crash-recovery retry re-claiming the SAME already-dispatched SEND_MESSAGE
        // step -- insertIfAbsent's (executionId, stepId, attemptNumber) uniqueness must prevent a
        // second real dispatch, exactly like a real duplicate-webhook-delivery race would.
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.setStatus(JourneyExecutionStatus.PENDING);
            exec.setCurrentStepOrder(0);
            exec.setAttemptCount(0);
            exec.setNextRunAt(LocalDateTime.now());
            executionRepository.save(exec);
        });
        executionRepository.claimEvaluationDue(executionId, LocalDateTime.now());
        journeyExecutionRunner.process(executionId, true);

        // insertIfAbsent's (executionId, stepId, attemptNumber) conflict must block the reprocess
        // BEFORE it ever reaches the chat turn -- proven by the LLM being called exactly once
        // despite two process() invocations (dry-run mode itself already guarantees whatsAppProvider
        // is never called at all -- see JourneyActionExecutor's Javadoc -- so that call is not the
        // right signal for "no duplicate side effect" here; the chat turn it would have re-triggered is).
        assertThat(actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId)).hasSize(1);
        verify(anthropicLlmProvider, Mockito.times(1)).complete(any());
        verify(whatsAppProvider, never()).sendTextMessage(any(), any(), any());
    }
}
