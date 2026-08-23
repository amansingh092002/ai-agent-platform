package com.aiagent.platform.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class AgentRepositoryTest {

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    private Organization persistOrganization(String slugPrefix) {
        Organization organization = new Organization();
        organization.setName("Org " + slugPrefix);
        organization.setSlug(slugPrefix + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Agent newAgent(UUID organizationId, String name, AgentStatus status) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName(name);
        agent.setDescription("test agent");
        agent.setSystemPrompt("You are a test agent.");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setMaxTokens(1024);
        agent.setStatus(status);
        return agent;
    }

    @Test
    void findByIdAndOrganizationIdOnlyMatchesTheOwningOrganization() {
        Organization orgA = persistOrganization("agent-repo-a");
        Organization orgB = persistOrganization("agent-repo-b");
        Agent agentInA = agentRepository.saveAndFlush(newAgent(orgA.getId(), "Agent In A", AgentStatus.ACTIVE));

        assertThat(agentRepository.findByIdAndOrganizationId(agentInA.getId(), orgA.getId())).isPresent();
        assertThat(agentRepository.findByIdAndOrganizationId(agentInA.getId(), orgB.getId())).isEmpty();
    }

    @Test
    void existsByIdAndOrganizationIdReflectsOwnership() {
        Organization orgA = persistOrganization("agent-repo-c");
        Organization orgB = persistOrganization("agent-repo-d");
        Agent agentInA = agentRepository.saveAndFlush(newAgent(orgA.getId(), "Agent In A2", AgentStatus.ACTIVE));

        assertThat(agentRepository.existsByIdAndOrganizationId(agentInA.getId(), orgA.getId())).isTrue();
        assertThat(agentRepository.existsByIdAndOrganizationId(agentInA.getId(), orgB.getId())).isFalse();
    }

    @Test
    void findByOrganizationIdReturnsOnlyThatOrganizationsAgents() {
        Organization orgA = persistOrganization("agent-repo-e");
        Organization orgB = persistOrganization("agent-repo-f");
        Agent agentInA = agentRepository.saveAndFlush(newAgent(orgA.getId(), "Only In A", AgentStatus.ACTIVE));
        agentRepository.saveAndFlush(newAgent(orgB.getId(), "Only In B", AgentStatus.ACTIVE));

        assertThat(agentRepository.findByOrganizationId(orgA.getId()))
                .extracting(Agent::getId)
                .containsExactly(agentInA.getId());
    }

    @Test
    void findByOrganizationIdAndStatusFiltersCorrectly() {
        Organization org = persistOrganization("agent-repo-g");
        Agent activeAgent = agentRepository.saveAndFlush(newAgent(org.getId(), "Active Agent", AgentStatus.ACTIVE));
        agentRepository.saveAndFlush(newAgent(org.getId(), "Archived Agent", AgentStatus.ARCHIVED));

        assertThat(agentRepository.findByOrganizationIdAndStatus(org.getId(), AgentStatus.ACTIVE))
                .extracting(Agent::getId)
                .containsExactly(activeAgent.getId());
        assertThat(agentRepository.findByOrganizationIdAndStatus(org.getId(), AgentStatus.INACTIVE)).isEmpty();
    }
}
