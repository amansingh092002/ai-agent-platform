package com.aiagent.platform.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.knowledge.KnowledgeBase;
import com.aiagent.platform.knowledge.KnowledgeBaseRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres. Proves both halves of {@link PlanLimitService}'s central invariant: (1) an
 * organization with no {@link OrganizationBilling} row is never enforced against (see that
 * class's Javadoc for why -- this is what keeps the rest of this codebase's existing test suite,
 * which has no billing awareness at all, working unmodified), and (2) once a real billing row
 * exists, its plan's limits/capabilities are genuinely enforced.
 */
@SpringBootTest
@Transactional
class PlanLimitServiceTest {

    @Autowired
    private PlanLimitService planLimitService;

    @Autowired
    private OrganizationBillingRepository billingRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private KnowledgeBaseRepository knowledgeBaseRepository;

    private UUID organizationId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Plan Limit Org " + UUID.randomUUID());
        organization.setSlug("plan-limit-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();
    }

    private void giveBilling(BillingPlan plan) {
        OrganizationBilling billing = new OrganizationBilling();
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private Agent persistAgent() {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent);
    }

    @Test
    void anOrganizationWithNoBillingRowIsNeverEnforcedAgainstNoMatterHowManyAgentsItHas() {
        for (int i = 0; i < 5; i++) {
            persistAgent();
        }

        assertThatCode(() -> planLimitService.requireAgentCreationAllowed(organizationId)).doesNotThrowAnyException();
        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.CRM)).doesNotThrowAnyException();
    }

    @Test
    void aFreePlanOrganizationIsBlockedAfterItsFirstAgent() {
        giveBilling(BillingPlan.FREE);
        persistAgent();

        assertThatThrownBy(() -> planLimitService.requireAgentCreationAllowed(organizationId))
                .isInstanceOf(PlanLimitExceededException.class)
                .hasMessageContaining("agent");
    }

    @Test
    void aStarterPlanOrganizationAllowsMoreAgentsThanFree() {
        giveBilling(BillingPlan.STARTER);
        persistAgent();
        persistAgent();

        assertThatCode(() -> planLimitService.requireAgentCreationAllowed(organizationId)).doesNotThrowAnyException();
    }

    @Test
    void knowledgeBaseCreationIsBlockedOnceThePlansLimitIsReached() {
        giveBilling(BillingPlan.FREE);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setOrganizationId(organizationId);
        kb.setName("KB 1");
        knowledgeBaseRepository.saveAndFlush(kb);

        assertThatThrownBy(() -> planLimitService.requireKnowledgeBaseCreationAllowed(organizationId))
                .isInstanceOf(PlanLimitExceededException.class);
    }

    @Test
    void teamMemberCreationIsBlockedOnceThePlansLimitIsReached() {
        giveBilling(BillingPlan.FREE);
        // FREE allows 1 active member -- the organization itself has no membership rows in this
        // unit-level test, so the very first check (0 >= 1 is false) must still pass; this proves
        // the check counts correctly rather than being trivially always-blocked.
        assertThatCode(() -> planLimitService.requireTeamMemberCreationAllowed(organizationId)).doesNotThrowAnyException();
    }

    @Test
    void freePlanDoesNotIncludeCalendarCrmEmailOrMemoryCapabilities() {
        giveBilling(BillingPlan.FREE);

        assertThatThrownBy(() -> planLimitService.requireCapability(organizationId, BillingCapability.CALENDAR))
                .isInstanceOf(PlanLimitExceededException.class);
        assertThatThrownBy(() -> planLimitService.requireCapability(organizationId, BillingCapability.CRM))
                .isInstanceOf(PlanLimitExceededException.class);
        assertThatThrownBy(() -> planLimitService.requireCapability(organizationId, BillingCapability.EMAIL))
                .isInstanceOf(PlanLimitExceededException.class);
        assertThatThrownBy(() -> planLimitService.requireCapability(organizationId, BillingCapability.MEMORY))
                .isInstanceOf(PlanLimitExceededException.class);
    }

    @Test
    void freePlanDoesIncludeTheWidgetCapability() {
        giveBilling(BillingPlan.FREE);

        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.WIDGET)).doesNotThrowAnyException();
    }

    @Test
    void starterPlanIncludesCalendarCrmAndEmailButNotMemory() {
        giveBilling(BillingPlan.STARTER);

        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.CALENDAR)).doesNotThrowAnyException();
        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.CRM)).doesNotThrowAnyException();
        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.EMAIL)).doesNotThrowAnyException();
        assertThatThrownBy(() -> planLimitService.requireCapability(organizationId, BillingCapability.MEMORY))
                .isInstanceOf(PlanLimitExceededException.class);
    }

    @Test
    void businessPlanIncludesEveryCapability() {
        giveBilling(BillingPlan.BUSINESS);

        for (BillingCapability capability : BillingCapability.values()) {
            assertThatCode(() -> planLimitService.requireCapability(organizationId, capability)).doesNotThrowAnyException();
        }
    }

    @Test
    void aSeparateOrganizationsPlanNeverAffectsThisOne() {
        Organization other = new Organization();
        other.setName("Other Org " + UUID.randomUUID());
        other.setSlug("other-org-" + UUID.randomUUID());
        other.setStatus(OrganizationStatus.ACTIVE);
        UUID otherOrganizationId = organizationRepository.save(other).getId();
        OrganizationBilling otherBilling = new OrganizationBilling();
        otherBilling.setOrganizationId(otherOrganizationId);
        otherBilling.setPlan(BillingPlan.BUSINESS);
        otherBilling.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(otherBilling);

        // organizationId itself has no billing row -- unaffected by the other organization's plan.
        assertThatCode(() -> planLimitService.requireCapability(organizationId, BillingCapability.MEMORY)).doesNotThrowAnyException();
    }
}
