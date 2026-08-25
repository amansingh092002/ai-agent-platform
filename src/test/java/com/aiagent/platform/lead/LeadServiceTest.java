package com.aiagent.platform.lead;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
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
 * Real Postgres (not mocked): {@link Lead}'s FK constraints require a real organization/agent
 * row, and the partial unique indexes ({@code uq_leads_org_email}/{@code uq_leads_org_phone}, see
 * V16) are exactly what {@link LeadService}'s duplicate handling is built around -- worth
 * exercising against the real constraint, not just the application-level check-then-act logic.
 */
@SpringBootTest
@Transactional
class LeadServiceTest {

    @Autowired
    private LeadService leadService;

    @Autowired
    private LeadRepository leadRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private UUID organizationId;
    private UUID agentId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Lead Test Org " + UUID.randomUUID());
        organization.setSlug("lead-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Lead Test Agent");
        agent.setSystemPrompt("You are a sales agent.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();
    }

    @Test
    void capturingANewLeadWithAnEmailPersistsItWithStatusNew() {
        UUID conversationId = UUID.randomUUID();

        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, conversationId, "Jane Doe", "jane@example.com", null, "Acme Inc", "Wants a demo", "website chat");

        assertThat(outcome.isNewLead()).isTrue();
        assertThat(outcome.lead().getId()).isNotNull();
        assertThat(outcome.lead().getStatus()).isEqualTo(LeadStatus.NEW);
        assertThat(outcome.lead().getOrganizationId()).isEqualTo(organizationId);
        assertThat(outcome.lead().getAgentId()).isEqualTo(agentId);
        assertThat(outcome.lead().getConversationId()).isEqualTo(conversationId);
        assertThat(outcome.lead().getEmail()).isEqualTo("jane@example.com");
        assertThat(outcome.lead().getCompany()).isEqualTo("Acme Inc");
    }

    @Test
    void capturingALeadWithAPhoneOnlyIsAcceptedWhenNoEmailIsProvided() {
        LeadCaptureOutcome outcome = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "John Smith", null, "+1 555 123 4567", null, null, null);

        assertThat(outcome.isNewLead()).isTrue();
        assertThat(outcome.lead().getPhone()).isEqualTo("+1 555 123 4567");
    }

    @Test
    void aSecondCaptureWithTheSameEmailInTheSameOrganizationUpdatesTheExistingLeadInsteadOfDuplicating() {
        leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", "jane@example.com", null, null, "First inquiry", null);

        LeadCaptureOutcome second = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "Jane Doe", "JANE@EXAMPLE.COM", null, null, "Follow-up inquiry", null);

        assertThat(second.isNewLead()).isFalse();
        assertThat(second.lead().getRequirement()).isEqualTo("Follow-up inquiry");
        assertThat(leadRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId)).hasSize(1);
    }

    @Test
    void aSecondCaptureWithTheSamePhoneAndNoEmailUpdatesTheExistingLeadInsteadOfDuplicating() {
        leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "John Smith", null, "5551234567", null, null, null);

        LeadCaptureOutcome second = leadService.captureLead(
                organizationId, agentId, UUID.randomUUID(), "John Smith", null, "5551234567", "New Co", null, null);

        assertThat(second.isNewLead()).isFalse();
        assertThat(second.lead().getCompany()).isEqualTo("New Co");
        assertThat(leadRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId)).hasSize(1);
    }

    @Test
    void theSameEmailInADifferentOrganizationIsATotallySeparateLead() {
        Organization otherOrg = new Organization();
        otherOrg.setName("Other Org " + UUID.randomUUID());
        otherOrg.setSlug("other-org-" + UUID.randomUUID());
        otherOrg.setStatus(OrganizationStatus.ACTIVE);
        UUID otherOrganizationId = organizationRepository.save(otherOrg).getId();
        Agent otherAgent = new Agent();
        otherAgent.setOrganizationId(otherOrganizationId);
        otherAgent.setName("Other Agent");
        otherAgent.setSystemPrompt("You are helpful.");
        otherAgent.setModel("claude-sonnet-5");
        otherAgent.setProvider(LlmProviderType.ANTHROPIC);
        otherAgent.setTemperature(0.7);
        otherAgent.setMaxTokens(500);
        otherAgent.setStatus(AgentStatus.ACTIVE);
        UUID otherAgentId = agentRepository.save(otherAgent).getId();

        leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", "shared@example.com", null, null, null, null);
        LeadCaptureOutcome outcomeInOtherOrg = leadService.captureLead(
                otherOrganizationId, otherAgentId, UUID.randomUUID(), "Jane Doe", "shared@example.com", null, null, null, null);

        assertThat(outcomeInOtherOrg.isNewLead()).isTrue();
        assertThat(leadRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId)).hasSize(1);
        assertThat(leadRepository.findByOrganizationIdOrderByCreatedAtDesc(otherOrganizationId)).hasSize(1);
    }

    @Test
    void aBlankNameIsRejected() {
        assertThatThrownBy(() -> leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "  ", "jane@example.com", null, null, null, null))
                .isInstanceOf(LeadValidationException.class);
    }

    @Test
    void neitherEmailNorPhoneIsRejected() {
        assertThatThrownBy(() -> leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", null, null, null, null, null))
                .isInstanceOf(LeadValidationException.class);
    }

    @Test
    void aMalformedEmailIsRejected() {
        assertThatThrownBy(() -> leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", "not-an-email", null, null, null, null))
                .isInstanceOf(LeadValidationException.class);
    }

    @Test
    void aMalformedPhoneIsRejected() {
        assertThatThrownBy(() -> leadService.captureLead(organizationId, agentId, UUID.randomUUID(), "Jane Doe", null, "call me maybe", null, null, null))
                .isInstanceOf(LeadValidationException.class);
    }
}
