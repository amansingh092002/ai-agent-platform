package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import com.aiagent.platform.customer360.CustomerRepository;
import com.aiagent.platform.instagram.InstagramChatService;
import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.instagram.OrganizationInstagramConnection;
import com.aiagent.platform.instagram.OrganizationInstagramConnectionRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.voice.OutboundCallService;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppChatService;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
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
 * The core engine test: proves {@link JourneyExecutionRunner}'s channel-selection algorithm
 * (section 10), the "skip unavailable step, advance to the next one" fallback behavior (section
 * 35's worked example), that entitlement is ALWAYS re-resolved fresh at execution time rather than
 * trusted from journey-creation time (sections 36-38), and the WAIT step's scheduling. Only
 * {@link WhatsAppChatService}/{@link InstagramChatService}/{@link OutboundCallService} are mocked
 * (no automated test ever calls a real Meta/Twilio endpoint) -- every entitlement/repository path
 * is real Postgres.
 */
@SpringBootTest
@Transactional
class JourneyExecutionRunnerTest {

    @Autowired
    private JourneyExecutionRunner runner;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private JourneyActionAttemptRepository actionAttemptRepository;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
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
    private ObjectMapper objectMapper;

    @MockitoBean
    private WhatsAppChatService whatsAppChatService;
    @MockitoBean
    private InstagramChatService instagramChatService;
    @MockitoBean
    private OutboundCallService outboundCallService;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Runner Test Org " + UUID.randomUUID());
        organization.setSlug("journey-runner-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Runner Test Agent " + UUID.randomUUID());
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
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId("PHONE_" + UUID.randomUUID());
        connection.setStatus(WhatsAppConnectionStatus.CONNECTED);
        whatsAppConnectionRepository.saveAndFlush(connection);
    }

    private void connectInstagram(UUID organizationId) {
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(organizationId);
        connection.setInstagramBusinessAccountId("biz-" + UUID.randomUUID());
        connection.setStatus(InstagramConnectionStatus.CONNECTED);
        instagramConnectionRepository.saveAndFlush(connection);
    }

    private UUID createCustomerWithIdentity(UUID organizationId, ConversationChannel channel, String externalId, boolean verified) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();

        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(customerId);
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setVerified(verified);
        identity.setReachable(true);
        identityRepository.saveAndFlush(identity);
        return customerId;
    }

    private UUID createJourney(UUID organizationId, UUID agentId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Runner Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        return journeyRepository.saveAndFlush(journey).getId();
    }

    private UUID createExecution(
            UUID organizationId, UUID journeyId, UUID agentId, UUID customerId, ConversationChannel sourceChannel, List<JourneyStepSnapshot> steps) {
        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot(objectMapper.writeValueAsString(steps));
        execution.setCustomerId(customerId);
        execution.setAgentId(agentId);
        execution.setSourceChannel(sourceChannel);
        execution.setPrimaryChannel(sourceChannel);
        execution.setStage(CustomerJourneyStage.NEW);
        execution.setCurrentStepOrder(steps.get(0).stepOrder());
        execution.setStatus(JourneyExecutionStatus.PROCESSING); // simulate an already-claimed execution
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(30));
        return executionRepository.saveAndFlush(execution).getId();
    }

    @Test
    void aSendMessageStepOnTheAvailableSourceChannelDispatchesAndAdvancesToTheWaitStep() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.WHATSAPP, "15551110000", true);
        List<JourneyStepSnapshot> steps = List.of(
                new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.SEND_MESSAGE, null, List.of(), null, "Follow up", null, null, null, null, null, null, null, null),
                new JourneyStepSnapshot(UUID.randomUUID(), 1, JourneyStepType.WAIT, null, List.of(), 60, null, null, null, null, null, null, null, null, null),
                new JourneyStepSnapshot(UUID.randomUUID(), 2, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, ConversationChannel.WHATSAPP, steps);

        runner.process(executionId);

        verify(whatsAppChatService).handleInboundMessage(eq(orgId), eq(agentId), eq("15551110000"), eq("Follow up"), eq(false));
        JourneyExecution afterSend = executionRepository.findById(executionId).orElseThrow();
        assertThat(afterSend.getCurrentStepOrder()).isEqualTo(1);
        assertThat(afterSend.getStatus()).isEqualTo(JourneyExecutionStatus.PENDING);
        assertThat(afterSend.getNextRunAt()).isBeforeOrEqualTo(LocalDateTime.now());
        List<JourneyActionAttempt> attempts = actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getSelectedChannel()).isEqualTo(ConversationChannel.WHATSAPP);
        assertThat(attempts.get(0).getOutcome()).isEqualTo(JourneyActionOutcome.SUCCESS);

        // Simulate the scheduler's next tick claiming the now-due WAIT step.
        afterSend.setStatus(JourneyExecutionStatus.PROCESSING);
        executionRepository.save(afterSend);
        runner.process(executionId);

        JourneyExecution afterWait = executionRepository.findById(executionId).orElseThrow();
        assertThat(afterWait.getCurrentStepOrder()).isEqualTo(2);
        assertThat(afterWait.getStatus()).isEqualTo(JourneyExecutionStatus.PENDING);
        assertThat(afterWait.getNextRunAt()).isAfter(LocalDateTime.now().plusMinutes(59));
    }

    @Test
    void aMakeCallStepIsSkippedWhenVoiceIsNotSubscribedAndTheExecutionAdvancesToTheNextStepAnyway() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.FREE); // Voice not subscribed on FREE
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.VOICE, "15552220000", true);
        List<JourneyStepSnapshot> steps = List.of(
                new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.MAKE_CALL, null, List.of(), null, "Follow-up call", null, null, null, null, null, null, null, null),
                new JourneyStepSnapshot(UUID.randomUUID(), 1, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, ConversationChannel.VOICE, steps);

        runner.process(executionId);

        verify(outboundCallService, never()).scheduleSystemTriggered(any(), any(), anyString(), any(), any(), any(), anyString(), any(), any());
        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getCurrentStepOrder()).isEqualTo(1);
        List<JourneyActionAttempt> attempts = actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getOutcome()).isEqualTo(JourneyActionOutcome.SKIPPED);
        assertThat(attempts.get(0).getDecision()).isEqualTo(ChannelAvailabilityAction.NOT_SUBSCRIBED);
    }

    @Test
    void entitlementIsReResolvedFreshAtExecutionTimeNeverTrustedFromJourneyCreationTime() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectInstagram(orgId);
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.INSTAGRAM, "igsid-runner-1", false);
        List<JourneyStepSnapshot> steps = List.of(
                new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.SEND_MESSAGE, ConversationChannel.INSTAGRAM, List.of(), null, "Hi", null, null, null, null, null, null, null, null),
                new JourneyStepSnapshot(UUID.randomUUID(), 1, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, ConversationChannel.INSTAGRAM, steps);

        // Downgrade AFTER the execution was created but BEFORE it is processed.
        giveBilling(orgId, BillingPlan.FREE);

        runner.process(executionId);

        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        List<JourneyActionAttempt> attempts = actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(attempts.get(0).getDecision()).isEqualTo(ChannelAvailabilityAction.NOT_SUBSCRIBED);
    }

    @Test
    void aJourneyPastItsExpirationNeverTakesAnyFurtherAction() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.WHATSAPP, "15553330000", true);
        List<JourneyStepSnapshot> steps = List.of(
                new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.SEND_MESSAGE, null, List.of(), null, "Hi", null, null, null, null, null, null, null, null),
                new JourneyStepSnapshot(UUID.randomUUID(), 1, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, ConversationChannel.WHATSAPP, steps);
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.setExpiresAt(LocalDateTime.now().minusMinutes(1));
            executionRepository.save(exec);
        });

        runner.process(executionId);

        verify(whatsAppChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus()).isEqualTo(JourneyExecutionStatus.EXPIRED);
    }

    @Test
    void anEndStepCompletesTheExecution() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId);
        List<JourneyStepSnapshot> steps = List.of(new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID executionId = createExecution(orgId, journeyId, agentId, null, ConversationChannel.WHATSAPP, steps);

        runner.process(executionId);

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getStatus()).isEqualTo(JourneyExecutionStatus.COMPLETED);
        assertThat(execution.getEndedReason()).isEqualTo("JOURNEY_COMPLETED");
    }

    @Test
    void aNonProcessingExecutionIsIgnoredSoAnUnclaimedOrAlreadyHandledRowIsNeverDoubleProcessed() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId);
        List<JourneyStepSnapshot> steps = List.of(new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null));
        UUID executionId = createExecution(orgId, journeyId, agentId, null, ConversationChannel.WHATSAPP, steps);
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.setStatus(JourneyExecutionStatus.PENDING); // not PROCESSING -- i.e. never claimed
            executionRepository.save(exec);
        });

        runner.process(executionId);

        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus()).isEqualTo(JourneyExecutionStatus.PENDING);
    }
}
