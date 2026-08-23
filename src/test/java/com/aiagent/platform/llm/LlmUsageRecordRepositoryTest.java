package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class LlmUsageRecordRepositoryTest {

    @Autowired
    private LlmUsageRecordRepository usageRecordRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private Organization persistOrganization(String slugPrefix) {
        Organization organization = new Organization();
        organization.setName("Org " + slugPrefix);
        organization.setSlug(slugPrefix + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Agent persistAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Test Agent");
        agent.setSystemPrompt("You are a test agent.");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setMaxTokens(1024);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent);
    }

    private LlmUsageRecord persistRecord(UUID organizationId, UUID agentId, LlmProviderType provider, String model, int totalTokens, UsageRequestStatus status) {
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(provider);
        record.setModel(model);
        record.setInputTokens(totalTokens);
        record.setOutputTokens(0);
        record.setTotalTokens(totalTokens);
        record.setStatus(status);
        return usageRecordRepository.saveAndFlush(record);
    }

    @Test
    void findByOrganizationIdReturnsOnlyThatOrganizationsRecords() {
        Organization orgA = persistOrganization("usage-repo-a");
        Organization orgB = persistOrganization("usage-repo-b");
        Agent agentA = persistAgent(orgA.getId());
        Agent agentB = persistAgent(orgB.getId());
        LlmUsageRecord recordInA = persistRecord(orgA.getId(), agentA.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        persistRecord(orgB.getId(), agentB.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);

        assertThat(usageRecordRepository.findByOrganizationId(orgA.getId()))
                .extracting(LlmUsageRecord::getId)
                .containsExactly(recordInA.getId());
    }

    @Test
    void findByAgentIdReturnsOnlyThatAgentsRecords() {
        Organization organization = persistOrganization("usage-repo-agent");
        Agent agentOne = persistAgent(organization.getId());
        Agent agentTwo = persistAgent(organization.getId());
        LlmUsageRecord recordForAgentOne = persistRecord(organization.getId(), agentOne.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        persistRecord(organization.getId(), agentTwo.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);

        assertThat(usageRecordRepository.findByAgentId(agentOne.getId()))
                .extracting(LlmUsageRecord::getId)
                .containsExactly(recordForAgentOne.getId());
    }

    @Test
    void findByProviderAndModelFiltersCorrectly() {
        Organization organization = persistOrganization("usage-repo-provider");
        Agent agent = persistAgent(organization.getId());
        LlmUsageRecord claudeRecord = persistRecord(organization.getId(), agent.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        persistRecord(organization.getId(), agent.getId(), LlmProviderType.OPENAI, "gpt-5", 10, UsageRequestStatus.SUCCESS);

        assertThat(usageRecordRepository.findByProviderAndModel(LlmProviderType.ANTHROPIC, "claude-sonnet-5"))
                .extracting(LlmUsageRecord::getId)
                .containsExactly(claudeRecord.getId());
    }

    @Test
    void sumTotalTokensByOrganizationIdSinceSumsOnlyMatchingRecords() {
        Organization organization = persistOrganization("usage-repo-sum");
        Agent agent = persistAgent(organization.getId());
        persistRecord(organization.getId(), agent.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 100, UsageRequestStatus.SUCCESS);
        persistRecord(organization.getId(), agent.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 50, UsageRequestStatus.SUCCESS);

        long total = usageRecordRepository.sumTotalTokensByOrganizationIdSince(
                organization.getId(), LocalDateTime.now().minusHours(1));

        assertThat(total).isEqualTo(150);
        assertThat(usageRecordRepository.sumTotalTokensByOrganizationIdSince(organization.getId(), LocalDateTime.now().plusHours(1)))
                .isZero();
    }

    @Test
    void countByOrganizationIdAndCreatedAtGreaterThanEqualCountsBothSuccessAndFailure() {
        Organization organization = persistOrganization("usage-repo-count");
        Agent agent = persistAgent(organization.getId());
        persistRecord(organization.getId(), agent.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, UsageRequestStatus.SUCCESS);
        persistRecord(organization.getId(), agent.getId(), LlmProviderType.ANTHROPIC, "claude-sonnet-5", 0, UsageRequestStatus.FAILURE);

        long count = usageRecordRepository.countByOrganizationIdAndCreatedAtGreaterThanEqual(
                organization.getId(), LocalDateTime.now().minusHours(1));

        assertThat(count).isEqualTo(2);
    }
}
