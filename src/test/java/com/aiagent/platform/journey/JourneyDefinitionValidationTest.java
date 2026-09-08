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
import com.aiagent.platform.journey.dto.JourneyResponse;
import com.aiagent.platform.journey.dto.JourneyStepInput;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * Section 8's "reject a malformed graph at save time, never execute an invalid definition"
 * requirement -- proves {@link CustomerJourneyService}'s branch-index resolution (the two-pass
 * UUID-pre-generation scheme, see {@code saveSteps}'s Javadoc) and its condition-graph validation
 * rules, both at journey creation and via {@link JourneyStepRepository} to confirm what actually
 * got persisted.
 */
@SpringBootTest
@Transactional
class JourneyDefinitionValidationTest {

    @Autowired
    private CustomerJourneyService journeyService;
    @Autowired
    private JourneyStepRepository stepRepository;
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

    private static long nextUserId = 950_000_000L;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Journey Validation Test Org " + UUID.randomUUID());
        organization.setSlug("journey-validation-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Journey Validation Test Agent " + UUID.randomUUID());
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

    private void giveBusinessBilling(UUID organizationId) {
        OrganizationBilling billing = new OrganizationBilling();
        billing.setOrganizationId(organizationId);
        billing.setPlan(BillingPlan.BUSINESS);
        billing.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private JourneyStepInput conditionStep(ConditionField field, ConditionOperator operator, String value, Integer onTrueIndex, Integer onFalseIndex) {
        return new JourneyStepInput(JourneyStepType.CONDITION, null, null, null, null, null, field, operator, value, onTrueIndex, onFalseIndex, null, null);
    }

    private JourneyStepInput endStep() {
        return new JourneyStepInput(JourneyStepType.END, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void aConditionStepWithBranchIndicesResolvesToTheCorrectStepIdsOnSave() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "Branching Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(
                        conditionStep(ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, 1, 2),
                        endStep(),
                        endStep()));

        JourneyResponse response = journeyService.create(orgId, ownerId, request);

        List<JourneyStep> persisted = stepRepository.findByJourneyIdOrderByStepOrderAsc(response.id());
        assertThat(persisted).hasSize(3);
        JourneyStep conditionStep = persisted.get(0);
        assertThat(conditionStep.getOnTrueStepId()).isEqualTo(persisted.get(1).getId());
        assertThat(conditionStep.getOnFalseStepId()).isEqualTo(persisted.get(2).getId());

        // The response's own recomputed indices must match what was requested.
        assertThat(response.steps().get(0).onTrueStepIndex()).isEqualTo(1);
        assertThat(response.steps().get(0).onFalseStepIndex()).isEqualTo(2);
    }

    @Test
    void aBranchIndexOutOfRangeIsRejected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "Bad Branch Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, 5, null), endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aConditionStepCannotBranchToItself() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "Self Branch Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, 0, null), endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aConditionFieldWithoutAnOperatorIsRejected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "Missing Operator Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CUSTOMER_HAS_WHATSAPP, null, null, 1, null), endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void anOperatorRequiringAValueWithoutOneIsRejected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "Missing Value Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.LEAD_STATUS, ConditionOperator.EQUALS, null, 1, null), endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aConditionFieldWithNoBranchTargetAtAllIsRejected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest request = new CreateJourneyRequest(
                "No Branch Target Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CUSTOMER_HAS_WHATSAPP, ConditionOperator.IS_TRUE, null, null, null), endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }

    @Test
    void aChannelAvailableConditionRequiresAParseableChannelName() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        CreateJourneyRequest badChannel = new CreateJourneyRequest(
                "Bad Channel Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CHANNEL_AVAILABLE, ConditionOperator.IS_TRUE, "CARRIER_PIGEON", 1, null), endStep()));
        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, badChannel)).isInstanceOf(InvalidJourneyDefinitionException.class);

        CreateJourneyRequest goodChannel = new CreateJourneyRequest(
                "Good Channel Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null,
                List.of(conditionStep(ConditionField.CHANNEL_AVAILABLE, ConditionOperator.IS_TRUE, ConversationChannel.VOICE.name(), 1, null), endStep()));
        assertThat(journeyService.create(orgId, ownerId, goodChannel).steps()).hasSize(2);
    }

    @Test
    void aNonConditionStepMayNotSpecifyAConditionFieldOrBranchTarget() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBusinessBilling(orgId);
        Long ownerId = addOwner(orgId);

        JourneyStepInput sendMessageWithCondition = new JourneyStepInput(
                JourneyStepType.SEND_MESSAGE, null, null, null, "Hi", null, ConditionField.CUSTOMER_HAS_WHATSAPP, null, null, null, null, null, null);
        CreateJourneyRequest request = new CreateJourneyRequest(
                "Misplaced Condition Journey", null, JourneyTriggerType.LEAD_CREATED, agentId, null, List.of(sendMessageWithCondition, endStep()));

        assertThatThrownBy(() -> journeyService.create(orgId, ownerId, request)).isInstanceOf(InvalidJourneyDefinitionException.class);
    }
}
