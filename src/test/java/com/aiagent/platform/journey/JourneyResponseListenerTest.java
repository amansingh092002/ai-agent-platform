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
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Section 13's mandatory customer-response cancellation: a genuine customer reply must cancel a
 * still-pending automated follow-up rather than let it fire a duplicate/stale outreach.
 */
@SpringBootTest
@Transactional
class JourneyResponseListenerTest {

    @Autowired
    private JourneyResponseListener listener;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private CustomerChannelIdentityRepository identityRepository;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private ObjectMapper objectMapper;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Response Test Org " + UUID.randomUUID());
        organization.setSlug("journey-response-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Response Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private UUID createCustomerWithIdentity(UUID organizationId, ConversationChannel channel, String externalId) {
        Customer customer = new Customer();
        customer.setOrganizationId(organizationId);
        UUID customerId = customerRepository.saveAndFlush(customer).getId();
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(customerId);
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setReachable(true);
        identityRepository.saveAndFlush(identity);
        return customerId;
    }

    private UUID createPendingExecution(UUID organizationId, UUID agentId, UUID customerId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Response Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        UUID journeyId = journeyRepository.saveAndFlush(journey).getId();

        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot(objectMapper.writeValueAsString(List.of(
                new JourneyStepSnapshot(UUID.randomUUID(), 0, JourneyStepType.WAIT, null, List.of(), 1440, null, null, null, null, null, null, null, null, null))));
        execution.setCustomerId(customerId);
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.WHATSAPP);
        execution.setPrimaryChannel(ConversationChannel.WHATSAPP);
        execution.setStatus(JourneyExecutionStatus.PENDING);
        execution.setNextRunAt(LocalDateTime.now().plusHours(24));
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(30));
        return executionRepository.saveAndFlush(execution).getId();
    }

    @Test
    void aCustomerReplyCancelsAPendingFollowUpAndRecordsWhyInsteadOfLeavingItStuckForever() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.WHATSAPP, "15551237777");
        UUID executionId = createPendingExecution(orgId, agentId, customerId);

        listener.onCustomerReplied(orgId, ConversationChannel.WHATSAPP, "15551237777");

        JourneyExecution execution = executionRepository.findById(executionId).orElseThrow();
        assertThat(execution.getStatus()).isEqualTo(JourneyExecutionStatus.COMPLETED);
        assertThat(execution.getEndedReason()).isEqualTo("CUSTOMER_RESPONDED");
        assertThat(execution.getNextRunAt()).isNull();
        assertThat(execution.getLastCustomerReplyAt()).isNotNull();
    }

    @Test
    void aReplyFromAnUnrelatedCustomerNeverCancelsSomeoneElsesPendingExecution() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID customerId = createCustomerWithIdentity(orgId, ConversationChannel.WHATSAPP, "15551238888");
        UUID executionId = createPendingExecution(orgId, agentId, customerId);

        listener.onCustomerReplied(orgId, ConversationChannel.WHATSAPP, "15559999999");

        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus()).isEqualTo(JourneyExecutionStatus.PENDING);
    }

    @Test
    void aReplyOnAnUnknownIdentityNeverThrows() {
        UUID orgId = createOrganization();

        listener.onCustomerReplied(orgId, ConversationChannel.WHATSAPP, "15550000000");
        // No exception -- the whole point is this must never fail the real-time inbound message path.
    }
}
