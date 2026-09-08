package com.aiagent.platform.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
import com.aiagent.platform.customer360.Customer;
import com.aiagent.platform.customer360.CustomerRepository;
import com.aiagent.platform.instagram.InstagramProvider;
import com.aiagent.platform.journey.CustomerJourney;
import com.aiagent.platform.journey.CustomerJourneyRepository;
import com.aiagent.platform.journey.JourneyExecution;
import com.aiagent.platform.journey.JourneyExecutionRepository;
import com.aiagent.platform.journey.JourneyExecutionStatus;
import com.aiagent.platform.journey.JourneyStep;
import com.aiagent.platform.journey.JourneyStepRepository;
import com.aiagent.platform.journey.JourneyStepType;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.llm.AnthropicLlmProvider;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.OrganizationLlmQuota;
import com.aiagent.platform.llm.OrganizationLlmQuotaRepository;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationAccessDeniedException;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMemberRepository;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.voice.OutboundCallService;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppProvider;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phase Q1.1 sections 2/22/24: proves, against the REAL Spring-wired {@link WhatsAppProvider}/
 * {@link InstagramProvider}/{@link OutboundCallService} beans (never a mock of the journey engine
 * itself), that a journey evaluation can NEVER perform a real customer-facing side effect; proves
 * tenant isolation holds for a forged cross-organization journey id; and proves replay (section
 * 18) produces an independent, equally dry-run-safe result.
 */
@SpringBootTest
@Transactional
class JourneyEvaluationSecurityAndDryRunTest {

    @Autowired
    private EvaluationRunner evaluationRunner;
    @Autowired
    private EvaluationService evaluationService;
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
    private OrganizationMemberRepository memberRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private OrganizationBillingRepository billingRepository;
    @Autowired
    private OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository;
    @Autowired
    private CustomerRepository customerRepository;
    @Autowired
    private CustomerJourneyRepository journeyRepository;
    @Autowired
    private JourneyStepRepository stepRepository;
    @Autowired
    private JourneyExecutionRepository executionRepository;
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

    private static long nextUserId = 990_000_000L;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Eval Security Test Org " + UUID.randomUUID());
        organization.setSlug("journey-eval-security-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        UUID organizationId = organizationRepository.saveAndFlush(organization).getId();
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(1_000_000L);
        quota.setMonthlyRequestLimit(1000);
        quota.setEnabled(true);
        llmQuotaRepository.saveAndFlush(quota);
        return organizationId;
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Eval Security Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private Long addOwner(UUID organizationId) {
        long userId = nextUserId++;
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organizationRepository.getReferenceById(organizationId));
        member.setUserId(userId);
        member.setRole(roleRepository.findByOrganizationIdIsNullAndName("OWNER").orElseThrow());
        member.setStatus(MembershipStatus.ACTIVE);
        memberRepository.saveAndFlush(member);
        return userId;
    }

    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = new OrganizationBilling();
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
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

    private UUID createJourney(UUID organizationId, UUID agentId, List<JourneyStep> steps) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Journey Eval Security Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.CONVERSATION_STARTED);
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
        return step;
    }

    private EvaluationDataset createDataset(UUID organizationId, UUID agentId) {
        EvaluationDataset dataset = new EvaluationDataset();
        dataset.setOrganizationId(organizationId);
        dataset.setAgentId(agentId);
        dataset.setName("Journey Eval Security Test Dataset " + UUID.randomUUID());
        return datasetRepository.saveAndFlush(dataset);
    }

    private EvaluationCase journeyCase(UUID datasetId, UUID journeyId) {
        EvaluationCase evalCase = new EvaluationCase();
        evalCase.setDatasetId(datasetId);
        evalCase.setInput("Journey security test case " + UUID.randomUUID());
        evalCase.setCaseType(EvaluationCaseType.JOURNEY);
        evalCase.setJourneyId(journeyId);
        evalCase.setTriggerType(JourneyTriggerType.CONVERSATION_STARTED);
        return evalCase;
    }

    @Test
    void aFullSendMessageJourneyCaseNeverInvokesAnyRealOutboundProvider() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Following up now.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        JourneyStep callStep = step(1, JourneyStepType.MAKE_CALL);
        callStep.setPurpose("Follow-up call");
        JourneyStep endStep = step(2, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, List.of(sendStep, callStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        caseRepository.saveAndFlush(journeyCase(dataset.getId(), journeyId));

        evaluationRunner.run(dataset);

        verify(whatsAppProvider, never()).sendTextMessage(any(), any(), any());
        verifyNoInteractions(instagramProvider);
        verify(outboundCallService, never()).scheduleSystemTriggered(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theEvaluationResultLinksDirectlyToTheRealJourneyExecutionItProduced() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId, List.of(step(0, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgId, agentId);
        caseRepository.saveAndFlush(journeyCase(dataset.getId(), journeyId));

        UUID runId = evaluationRunner.run(dataset);

        EvaluationResult result = resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0);
        assertThat(result.getJourneyExecutionId()).isNotNull();
        assertThat(result.getTraceId()).isNull(); // condition/trigger machinery produces no AgentTrace -- see JourneyExecutionRunner's Javadoc
    }

    @Test
    void aCallerFromAnotherOrganizationCannotRunOrReadThisDatasetsJourneyEvaluation() {
        UUID orgAId = createOrganization();
        UUID agentAId = createAgent(orgAId);
        UUID journeyId = createJourney(orgAId, agentAId, List.of(step(0, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgAId, agentAId);
        caseRepository.saveAndFlush(journeyCase(dataset.getId(), journeyId));

        UUID orgBId = createOrganization();
        Long orgBOwnerId = addOwner(orgBId);

        assertThatThrownBy(() -> evaluationService.runDataset(orgBId, dataset.getId(), orgBOwnerId))
                .isInstanceOf(EvaluationDatasetNotFoundException.class);
        assertThatThrownBy(() -> evaluationService.listCases(orgBId, dataset.getId(), orgBOwnerId))
                .isInstanceOf(EvaluationDatasetNotFoundException.class);
    }

    @Test
    void replayingAJourneyCaseResultProducesAnIndependentEquallyDryRunSafeResult() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId);
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Following up now.", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        JourneyStep sendStep = step(0, JourneyStepType.SEND_MESSAGE);
        sendStep.setPurpose("Follow up");
        JourneyStep endStep = step(1, JourneyStepType.END);
        UUID journeyId = createJourney(orgId, agentId, List.of(sendStep, endStep));

        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId);
        caseRepository.saveAndFlush(evalCase);

        UUID firstRunId = evaluationRunner.run(dataset);
        EvaluationResult firstResult = resultRepository.findByRunIdOrderByCreatedAtAsc(firstRunId).get(0);

        EvaluationResult replayed = evaluationService.replayResult(orgId, firstRunId, firstResult.getId(), ownerId);

        assertThat(replayed.getId()).isNotEqualTo(firstResult.getId());
        assertThat(replayed.getRunId()).isNotEqualTo(firstResult.getRunId());
        assertThat(replayed.getJourneyExecutionId()).isNotEqualTo(firstResult.getJourneyExecutionId());
        verify(whatsAppProvider, never()).sendTextMessage(any(), any(), any());
    }

    @Test
    void aMemberWithoutEvaluationManageCannotReplayAResult() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId, List.of(step(0, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgId, agentId);
        caseRepository.saveAndFlush(journeyCase(dataset.getId(), journeyId));
        UUID runId = evaluationRunner.run(dataset);
        EvaluationResult result = resultRepository.findByRunIdOrderByCreatedAtAsc(runId).get(0);

        long viewerId = nextUserId++;
        OrganizationMember viewer = new OrganizationMember();
        viewer.setOrganization(organizationRepository.getReferenceById(orgId));
        viewer.setUserId(viewerId);
        viewer.setRole(roleRepository.findByOrganizationIdIsNullAndName("VIEWER").orElseThrow());
        viewer.setStatus(MembershipStatus.ACTIVE);
        memberRepository.saveAndFlush(viewer);

        assertThatThrownBy(() -> evaluationService.replayResult(orgId, runId, result.getId(), viewerId))
                .isInstanceOf(OrganizationAccessDeniedException.class);
    }

    /**
     * Regression test for a real race condition found via manual E2E (section 25/29, see {@code
     * V34}'s migration comment): a {@code JourneyExecution} evaluation creates is a REAL,
     * committed row in the SAME table the production {@code JourneyScheduler} polls every {@code
     * app.journey.scheduler.poll-interval-seconds}. Before this fix, the real scheduler could win
     * a claim race and process an evaluation execution for REAL (non-dry-run) -- this proves the
     * production claim path ({@code claimDue}, exactly as {@code JourneyScheduler} calls it) can
     * never claim a row {@code JourneyEvaluationExecutor} created, and the evaluation-only claim
     * path ({@code claimEvaluationDue}) can never claim a real production row.
     */
    @Test
    void theRealProductionClaimPathCanNeverClaimAnEvaluationExecution() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        UUID journeyId = createJourney(orgId, agentId, List.of(step(0, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgId, agentId);
        caseRepository.saveAndFlush(journeyCase(dataset.getId(), journeyId));

        evaluationRunner.run(dataset);
        JourneyExecution evaluationExecution = executionRepository.findByJourneyIdOrderByCreatedAtDesc(journeyId).get(0);
        assertThat(evaluationExecution.isEvaluation()).isTrue();
        assertThat(evaluationExecution.getStatus()).isEqualTo(JourneyExecutionStatus.COMPLETED);

        // Simulate the row somehow still being PENDING when the real scheduler's poll runs (e.g. a
        // WAIT step) -- the REAL production claim must still refuse it, purely because it is
        // marked as an evaluation row, regardless of status/timing.
        evaluationExecution.setStatus(JourneyExecutionStatus.PENDING);
        evaluationExecution.setNextRunAt(java.time.LocalDateTime.now());
        executionRepository.save(evaluationExecution);

        int claimedByProduction = executionRepository.claimDue(evaluationExecution.getId(), java.time.LocalDateTime.now());
        assertThat(claimedByProduction).isZero();

        int claimedByEvaluation = executionRepository.claimEvaluationDue(evaluationExecution.getId(), java.time.LocalDateTime.now());
        assertThat(claimedByEvaluation).isEqualTo(1);
    }

    @Test
    void theRealProductionSchedulerPollNeverSelectsAnEvaluationExecutionInTheFirstPlace() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        JourneyStep waitStep = step(0, JourneyStepType.WAIT);
        waitStep.setWaitMinutes(1440);
        UUID journeyId = createJourney(orgId, agentId, List.of(waitStep, step(1, JourneyStepType.END)));
        EvaluationDataset dataset = createDataset(orgId, agentId);
        EvaluationCase evalCase = journeyCase(dataset.getId(), journeyId);
        caseRepository.saveAndFlush(evalCase);

        evaluationRunner.run(dataset);
        JourneyExecution evaluationExecution = executionRepository.findByJourneyIdOrderByCreatedAtDesc(journeyId).get(0);
        assertThat(evaluationExecution.isEvaluation()).isTrue();

        // Force it back into a state the production poll query WOULD otherwise select (PENDING, due now).
        evaluationExecution.setStatus(JourneyExecutionStatus.PENDING);
        evaluationExecution.setNextRunAt(java.time.LocalDateTime.now());
        executionRepository.save(evaluationExecution);

        List<JourneyExecution> dueForProduction = executionRepository.findByStatusAndNextRunAtLessThanEqualAndIsEvaluationFalseOrderByNextRunAtAsc(
                JourneyExecutionStatus.PENDING, java.time.LocalDateTime.now(), org.springframework.data.domain.PageRequest.of(0, 50));
        assertThat(dueForProduction).extracting(JourneyExecution::getId).doesNotContain(evaluationExecution.getId());
    }
}
