package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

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
 * Consolidates the smart-channel-selection test scope (entitlement boundary, response-history
 * scoring, plan-downgrade re-resolution, and the selection-reason trace) into one integration
 * suite, per the phase spec's own explicit consolidation allowance. The headline invariant under
 * test throughout: {@link SmartChannelSelector} can only ever choose among channels {@link
 * ChannelEntitlementResolver} has ALREADY marked {@code AVAILABLE} -- no score can make an
 * ineligible channel win.
 */
@SpringBootTest
@Transactional
class SmartChannelSelectionIntegrationTest {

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
        organization.setName("Smart Channel Test Org " + UUID.randomUUID());
        organization.setSlug("smart-channel-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Smart Channel Test Agent " + UUID.randomUUID());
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

    private UUID createCustomer(UUID organizationId) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        return customerRepository.saveAndFlush(customer).getId();
    }

    private void addIdentity(
            UUID organizationId, UUID customerId, ConversationChannel channel, String externalId, int messagesSent, int repliesReceived, LocalDateTime lastReplyAt) {
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(customerId);
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setVerified(channel == ConversationChannel.WHATSAPP || channel == ConversationChannel.VOICE);
        identity.setReachable(true);
        identity.setMessagesSent(messagesSent);
        identity.setRepliesReceived(repliesReceived);
        identity.setLastReplyAt(lastReplyAt);
        identityRepository.saveAndFlush(identity);
    }

    private UUID createJourney(UUID organizationId, UUID agentId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Smart Channel Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        return journeyRepository.saveAndFlush(journey).getId();
    }

    private JourneyStepSnapshot smartSendMessageStep(UUID id, int order) {
        return new JourneyStepSnapshot(
                id, order, JourneyStepType.SEND_MESSAGE, null, List.of(), null, "Follow up", null, null, null, null, null, null,
                ChannelSelectionMode.SMART, null);
    }

    private JourneyStepSnapshot endStep(UUID id, int order) {
        return new JourneyStepSnapshot(id, order, JourneyStepType.END, null, List.of(), null, null, null, null, null, null, null, null, null, null);
    }

    private UUID createExecution(UUID organizationId, UUID journeyId, UUID agentId, UUID customerId, List<JourneyStepSnapshot> steps) {
        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot(objectMapper.writeValueAsString(steps));
        execution.setCustomerId(customerId);
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.WEB);
        execution.setPrimaryChannel(ConversationChannel.WEB);
        execution.setStage(CustomerJourneyStage.NEW);
        execution.setCurrentStepOrder(steps.get(0).stepOrder());
        execution.setStatus(JourneyExecutionStatus.PROCESSING);
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(30));
        return executionRepository.saveAndFlush(execution).getId();
    }

    @Test
    void smartModeSelectsTheChannelWithTheStrongerResponseHistory() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        connectInstagram(orgId);
        UUID customerId = createCustomer(orgId);
        addIdentity(orgId, customerId, ConversationChannel.WHATSAPP, "15550001111", 10, 1, null); // 10% response rate
        addIdentity(orgId, customerId, ConversationChannel.INSTAGRAM, "igsid-smart-1", 10, 9, null); // 90% response rate
        UUID stepId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(smartSendMessageStep(stepId, 0), endStep(UUID.randomUUID(), 1));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        verify(instagramChatService).handleInboundMessage(eq(orgId), eq(agentId), eq("igsid-smart-1"), eq("Follow up"), eq(false));
        verify(whatsAppChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        List<JourneyActionAttempt> attempts = actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getSelectedChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
        assertThat(attempts.get(0).getSelectionReason()).isNotBlank().contains("INSTAGRAM");
    }

    @Test
    void smartModeNeverSelectsAnIneligibleChannelRegardlessOfItsResponseHistory() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId); // Instagram deliberately NOT connected -- NOT_CONNECTED, ineligible
        UUID customerId = createCustomer(orgId);
        addIdentity(orgId, customerId, ConversationChannel.WHATSAPP, "15550002222", 10, 1, null); // weak history
        addIdentity(orgId, customerId, ConversationChannel.INSTAGRAM, "igsid-smart-2", 10, 10, null); // perfect history, but ineligible
        UUID stepId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(smartSendMessageStep(stepId, 0), endStep(UUID.randomUUID(), 1));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        verify(whatsAppChatService).handleInboundMessage(eq(orgId), eq(agentId), eq("15550002222"), eq("Follow up"), eq(false));
        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        assertThat(actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId).get(0).getSelectedChannel())
                .isEqualTo(ConversationChannel.WHATSAPP);
    }

    @Test
    void aSuccessfulSmartDispatchIncrementsTheSelectedChannelsMessageSentCounter() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        UUID customerId = createCustomer(orgId);
        addIdentity(orgId, customerId, ConversationChannel.WHATSAPP, "15550003333", 0, 0, null);
        UUID stepId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(smartSendMessageStep(stepId, 0), endStep(UUID.randomUUID(), 1));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        runner.process(executionId);

        CustomerChannelIdentity identity = identityRepository.findByOrganizationIdAndCustomerId(orgId, customerId).stream()
                .filter(i -> i.getChannel() == ConversationChannel.WHATSAPP).findFirst().orElseThrow();
        assertThat(identity.getMessagesSent()).isEqualTo(1);
        assertThat(identity.getLastMessageSentAt()).isNotNull();
    }

    @Test
    void aPlanDowngradeAfterJourneyCreationRemovesEveryChannelFromSmartConsiderationAndTheStepIsSkipped() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        connectInstagram(orgId);
        UUID customerId = createCustomer(orgId);
        addIdentity(orgId, customerId, ConversationChannel.WHATSAPP, "15550004444", 5, 5, null);
        UUID stepId = UUID.randomUUID();
        List<JourneyStepSnapshot> steps = List.of(smartSendMessageStep(stepId, 0), endStep(UUID.randomUUID(), 1));
        UUID journeyId = createJourney(orgId, agentId);
        UUID executionId = createExecution(orgId, journeyId, agentId, customerId, steps);

        giveBilling(orgId, BillingPlan.FREE); // downgrade AFTER creation, BEFORE processing

        runner.process(executionId);

        verify(whatsAppChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        verify(instagramChatService, never()).handleInboundMessage(any(), any(), anyString(), anyString(), anyBoolean());
        List<JourneyActionAttempt> attempts = actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getOutcome()).isEqualTo(JourneyActionOutcome.SKIPPED);
        assertThat(executionRepository.findById(executionId).orElseThrow().getCurrentStepOrder()).isEqualTo(1);
    }
}
