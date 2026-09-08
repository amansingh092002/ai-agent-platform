package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.dto.CreateJourneyRequest;
import com.aiagent.platform.journey.dto.JourneyExecutionResponse;
import com.aiagent.platform.journey.dto.JourneyResponse;
import com.aiagent.platform.journey.dto.JourneyStepInput;
import com.aiagent.platform.journey.dto.UpdateJourneyRequest;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMemberRepository;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.aiagent.platform.organization.OrganizationAccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

/** CRUD, backend validation (section 45), plan gating, and cross-tenant isolation for {@link CustomerJourneyService}. */
@SpringBootTest
@Transactional
class CustomerJourneyServiceTest {

    @Autowired
    private CustomerJourneyService journeyService;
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
    private JourneyTriggerService journeyTriggerService;
    @Autowired
    private com.aiagent.platform.customer360.CustomerRepository customerRepository;

    private UUID createCustomer(UUID organizationId) {
        com.aiagent.platform.customer360.Customer customer = new com.aiagent.platform.customer360.Customer();
        customer.setOrganizationId(organizationId);
        return customerRepository.saveAndFlush(customer).getId();
    }

    private static long nextUserId = 900_000_000L;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Service Test Org " + UUID.randomUUID());
        organization.setSlug("journey-service-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Service Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private Long addMember(UUID organizationId, String roleName) {
        long userId = nextUserId++;
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organizationRepository.getReferenceById(organizationId));
        member.setUserId(userId);
        member.setRole(roleRepository.findByOrganizationIdIsNullAndName(roleName).orElseThrow());
        member.setStatus(MembershipStatus.ACTIVE);
        memberRepository.saveAndFlush(member);
        return userId;
    }

    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = new OrganizationBilling();
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private CreateJourneyRequest validRequest(UUID agentId) {
        return new CreateJourneyRequest(
                "New Lead Follow-up", "d", JourneyTriggerType.LEAD_CREATED, agentId, 43_200,
                List.of(
                        new JourneyStepInput(JourneyStepType.SEND_MESSAGE, null, null, null, "Follow up", null, null, null, null, null, null, null, null),
                        new JourneyStepInput(JourneyStepType.WAIT, null, null, 1440, null, null, null, null, null, null, null, null, null),
                        new JourneyStepInput(JourneyStepType.END, null, null, null, null, null, null, null, null, null, null, null, null)));
    }

    @Test
    void ownerCanCreateAJourneyWithValidSteps() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");

        JourneyResponse response = journeyService.create(orgId, ownerId, validRequest(agentId));

        assertThat(response.name()).isEqualTo("New Lead Follow-up");
        assertThat(response.steps()).hasSize(3);
        assertThat(response.enabled()).isTrue();
    }

    @Test
    void aMemberWithoutJourneyManageCannotCreateAJourney() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long memberId = addMember(orgId, "MEMBER");

        assertThatThrownBy(() -> journeyService.create(orgId, memberId, validRequest(agentId))).isInstanceOf(OrganizationAccessDeniedException.class);
    }

    @Test
    void aFreePlanOrganizationCannotCreateAJourneyAtAll() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.FREE);
        Long ownerId = addMember(orgId, "OWNER");

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, validRequest(agentId)))
                .isInstanceOf(com.aiagent.platform.billing.PlanLimitExceededException.class);
    }

    @Test
    void aJourneyMustEndWithAnEndOrHumanHandoffStep() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");
        CreateJourneyRequest invalid = new CreateJourneyRequest(
                "Bad Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(new JourneyStepInput(JourneyStepType.SEND_MESSAGE, null, null, null, "Hi", null, null, null, null, null, null, null, null)));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, invalid)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aWaitStepRequiresAPositiveWaitMinutes() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");
        CreateJourneyRequest invalid = new CreateJourneyRequest(
                "Bad Wait Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(
                        new JourneyStepInput(JourneyStepType.WAIT, null, null, null, null, null, null, null, null, null, null, null, null),
                        new JourneyStepInput(JourneyStepType.END, null, null, null, null, null, null, null, null, null, null, null, null)));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, invalid)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aForgedAgentIdFromAnotherOrganizationIsRejected() {
        UUID orgId = createOrganization();
        UUID otherOrgId = createOrganization();
        UUID foreignAgentId = createAgent(otherOrgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, validRequest(foreignAgentId)))
                .isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void updatingAJourneyReplacesItsStepsAndBumpsItsVersion() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");
        JourneyResponse created = journeyService.create(orgId, ownerId, validRequest(agentId));

        UpdateJourneyRequest update = new UpdateJourneyRequest(
                "Updated Name", "updated", 20_000, true,
                List.of(new JourneyStepInput(JourneyStepType.END, null, null, null, null, null, null, null, null, null, null, null, null)));
        JourneyResponse updated = journeyService.update(orgId, ownerId, created.id(), update);

        assertThat(updated.name()).isEqualTo("Updated Name");
        assertThat(updated.steps()).hasSize(1);
        assertThat(updated.version()).isGreaterThan(created.version());
    }

    @Test
    void aForgedJourneyIdFromAnotherOrganizationReturnsNotFound() {
        UUID orgA = createOrganization();
        UUID orgB = createOrganization();
        UUID agentId = createAgent(orgA);
        giveBilling(orgA, BillingPlan.BUSINESS);
        Long ownerA = addMember(orgA, "OWNER");
        Long ownerB = addMember(orgB, "OWNER");
        JourneyResponse created = journeyService.create(orgA, ownerA, validRequest(agentId));

        assertThatThrownBy(() -> journeyService.get(orgB, ownerB, created.id())).isInstanceOf(JourneyNotFoundException.class);
    }

    @Test
    void cancelingAPendingExecutionMarksItCanceledAndStopsFutureProcessing() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");
        JourneyResponse journey = journeyService.create(orgId, ownerId, validRequest(agentId));
        UUID customerId = createCustomer(orgId);
        journeyTriggerService.onTrustedEvent(orgId, agentId, JourneyTriggerType.LEAD_CREATED, customerId, null, ConversationChannel.WHATSAPP);
        JourneyExecutionResponse execution = journeyService.listExecutions(orgId, ownerId, 10).get(0);

        journeyService.cancelExecution(orgId, ownerId, execution.id());

        JourneyExecutionResponse canceled = journeyService.getExecution(orgId, ownerId, execution.id());
        assertThat(canceled.status()).isEqualTo(JourneyExecutionStatus.CANCELED);
    }

    @Test
    void aMemberWithoutJourneyManageCannotCancelAnExecution() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        Long ownerId = addMember(orgId, "OWNER");
        Long memberId = addMember(orgId, "MEMBER");
        journeyService.create(orgId, ownerId, validRequest(agentId));
        UUID customerId = createCustomer(orgId);
        journeyTriggerService.onTrustedEvent(orgId, agentId, JourneyTriggerType.LEAD_CREATED, customerId, null, ConversationChannel.WHATSAPP);
        JourneyExecutionResponse execution = journeyService.listExecutions(orgId, ownerId, 10).get(0);

        assertThatThrownBy(() -> journeyService.cancelExecution(orgId, memberId, execution.id())).isInstanceOf(OrganizationAccessDeniedException.class);
    }
}
