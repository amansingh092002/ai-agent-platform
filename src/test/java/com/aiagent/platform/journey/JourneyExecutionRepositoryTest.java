package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** Section 31's multi-instance-safety mechanism and section 30's idempotency key, tested against real Postgres. */
@SpringBootTest
@Transactional
class JourneyExecutionRepositoryTest {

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

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Execution Repo Test Org " + UUID.randomUUID());
        organization.setSlug("journey-execution-repo-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Execution Repo Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private UUID createDueExecution(UUID organizationId, UUID agentId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Claim Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        UUID journeyId = journeyRepository.saveAndFlush(journey).getId();

        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot("[]");
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.WHATSAPP);
        execution.setPrimaryChannel(ConversationChannel.WHATSAPP);
        execution.setStatus(JourneyExecutionStatus.PENDING);
        execution.setNextRunAt(LocalDateTime.now().minusMinutes(1));
        execution.setStartedAt(LocalDateTime.now());
        execution.setExpiresAt(LocalDateTime.now().plusDays(1));
        return executionRepository.saveAndFlush(execution).getId();
    }

    @Test
    void claimDueAtomicallyClaimsAPendingDueExecutionExactlyOnce() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID executionId = createDueExecution(orgId, agentId);

        int firstClaim = executionRepository.claimDue(executionId, LocalDateTime.now());
        int secondClaim = executionRepository.claimDue(executionId, LocalDateTime.now());

        assertThat(firstClaim).isEqualTo(1);
        assertThat(secondClaim).isEqualTo(0);
        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus()).isEqualTo(JourneyExecutionStatus.PROCESSING);
    }

    @Test
    void claimDueNeverClaimsAnExecutionThatIsNotYetDue() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID executionId = createDueExecution(orgId, agentId);
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.setNextRunAt(LocalDateTime.now().plusHours(1));
            executionRepository.save(exec);
        });

        int claimed = executionRepository.claimDue(executionId, LocalDateTime.now());

        assertThat(claimed).isEqualTo(0);
    }

    @Test
    void claimDueNeverClaimsAnAlreadyTerminalExecution() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID executionId = createDueExecution(orgId, agentId);
        executionRepository.findById(executionId).ifPresent(exec -> {
            exec.setStatus(JourneyExecutionStatus.COMPLETED);
            executionRepository.save(exec);
        });

        int claimed = executionRepository.claimDue(executionId, LocalDateTime.now());

        assertThat(claimed).isEqualTo(0);
    }

    @Test
    void insertIfAbsentEnforcesTheIdempotencyKeyAcrossTwoSimulatedWorkers() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID executionId = createDueExecution(orgId, agentId);
        UUID stepId = UUID.randomUUID();

        int firstWorker = actionAttemptRepository.insertIfAbsent(orgId, executionId, stepId, 1, "WHATSAPP", LocalDateTime.now());
        int secondWorker = actionAttemptRepository.insertIfAbsent(orgId, executionId, stepId, 1, "WHATSAPP", LocalDateTime.now());

        assertThat(firstWorker).isEqualTo(1);
        assertThat(secondWorker).isEqualTo(0);
        assertThat(actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId)).hasSize(1);
    }

    @Test
    void insertIfAbsentAllowsDifferentAttemptNumbersForTheSameStep() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID executionId = createDueExecution(orgId, agentId);
        UUID stepId = UUID.randomUUID();

        int first = actionAttemptRepository.insertIfAbsent(orgId, executionId, stepId, 1, "WHATSAPP", LocalDateTime.now());
        int second = actionAttemptRepository.insertIfAbsent(orgId, executionId, stepId, 2, "WHATSAPP", LocalDateTime.now());

        assertThat(first).isEqualTo(1);
        assertThat(second).isEqualTo(1);
        assertThat(actionAttemptRepository.findByExecutionIdOrderByCreatedAtAsc(executionId)).hasSize(2);
    }
}
