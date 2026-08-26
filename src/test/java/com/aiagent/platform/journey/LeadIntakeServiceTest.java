package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationAccessDeniedException;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMemberRepository;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.rbac.RoleRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sections 18/19's generic external lead intake: the credential -- never anything in the request
 * body -- is the ONLY thing that determines organization/agent ownership. Tenant-spoofing attempts
 * (a valid key for org A cannot touch org B, no matter what the request claims) are the headline
 * security scenario here.
 */
@SpringBootTest
@Transactional
class LeadIntakeServiceTest {

    @Autowired
    private LeadIntakeService leadIntakeService;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private OrganizationMemberRepository memberRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private LeadRepository leadRepository;

    private static long nextUserId = 800_000_000L;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Lead Intake Test Org " + UUID.randomUUID());
        organization.setSlug("lead-intake-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Lead Intake Test Agent " + UUID.randomUUID());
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

    @Test
    void enablingReturnsAUsableKeyThatIntakesALeadUnderTheCorrectOrganizationAndAgent() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);

        String apiKey = leadIntakeService.enable(orgId, ownerId, agentId);
        UUID leadId = leadIntakeService.intake(apiKey, "zapier", "Jane Doe", "15551234567", "jane@example.com", "ext-123");

        Lead lead = leadRepository.findById(leadId).orElseThrow();
        assertThat(lead.getOrganizationId()).isEqualTo(orgId);
        assertThat(lead.getAgentId()).isEqualTo(agentId);
        assertThat(lead.getName()).isEqualTo("Jane Doe");
        assertThat(lead.getSource()).contains("zapier").contains("ext-123");
    }

    @Test
    void anInvalidApiKeyIsRejected() {
        assertThatThrownBy(() -> leadIntakeService.intake("not-a-real-key", "src", "Jane Doe", null, null, null))
                .isInstanceOf(InvalidLeadIntakeCredentialException.class);
    }

    @Test
    void aDisabledCredentialIsRejectedEvenThoughItWasValidBeforeDisabling() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);
        String apiKey = leadIntakeService.enable(orgId, ownerId, agentId);

        leadIntakeService.disable(orgId, ownerId);

        assertThatThrownBy(() -> leadIntakeService.intake(apiKey, "src", "Jane Doe", null, null, null))
                .isInstanceOf(InvalidLeadIntakeCredentialException.class);
    }

    @Test
    void aKeyIssuedForOneOrganizationCanNeverIntakeALeadForAnotherOrganizationNoMatterWhatTheRequestClaims() {
        UUID orgA = createOrganization();
        UUID orgB = createOrganization();
        UUID agentA = createAgent(orgA);
        createAgent(orgB);
        Long ownerA = addOwner(orgA);
        String apiKeyForOrgA = leadIntakeService.enable(orgA, ownerA, agentA);

        // The request itself has no organizationId/agentId field at all -- the credential is the
        // ONLY signal. Prove the resulting lead can only ever land in orgA, never orgB.
        UUID leadId = leadIntakeService.intake(apiKeyForOrgA, "src", "Someone", "15550001234", null, null);

        Lead lead = leadRepository.findById(leadId).orElseThrow();
        assertThat(lead.getOrganizationId()).isEqualTo(orgA);
        assertThat(lead.getOrganizationId()).isNotEqualTo(orgB);
    }

    @Test
    void rotatingTheKeyInvalidatesThePreviousOne() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        Long ownerId = addOwner(orgId);
        String firstKey = leadIntakeService.enable(orgId, ownerId, agentId);

        String secondKey = leadIntakeService.enable(orgId, ownerId, agentId);

        assertThatThrownBy(() -> leadIntakeService.intake(firstKey, "src", "Someone", "15550005678", null, null))
                .isInstanceOf(InvalidLeadIntakeCredentialException.class);
        UUID leadId = leadIntakeService.intake(secondKey, "src", "Someone", "15550005678", null, null);
        assertThat(leadRepository.findById(leadId)).isPresent();
    }

    @Test
    void aMemberWithoutJourneyManageCannotEnableLeadIntake() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        long memberId = nextUserId++;
        OrganizationMember member = new OrganizationMember();
        member.setOrganization(organizationRepository.getReferenceById(orgId));
        member.setUserId(memberId);
        member.setRole(roleRepository.findByOrganizationIdIsNullAndName("MEMBER").orElseThrow());
        member.setStatus(MembershipStatus.ACTIVE);
        memberRepository.saveAndFlush(member);

        assertThatThrownBy(() -> leadIntakeService.enable(orgId, memberId, agentId)).isInstanceOf(OrganizationAccessDeniedException.class);
    }

    @Test
    void aForgedAgentFromAnotherOrganizationIsRejectedWhenEnabling() {
        UUID orgId = createOrganization();
        UUID otherOrgId = createOrganization();
        UUID foreignAgentId = createAgent(otherOrgId);
        Long ownerId = addOwner(orgId);

        assertThatThrownBy(() -> leadIntakeService.enable(orgId, ownerId, foreignAgentId))
                .isInstanceOf(InvalidLeadIntakeAgentAssignmentException.class);
    }
}
