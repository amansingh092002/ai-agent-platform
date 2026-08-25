package com.aiagent.platform.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (not mocked): {@code uq_agent_memories_subject_key} (see V19) is exactly what
 * {@link MemoryService#saveMemory}'s upsert is built around -- worth exercising against the real
 * constraint, matching {@code LeadServiceTest}'s identical reasoning for its own duplicate-index
 * tests.
 */
@SpringBootTest
@Transactional
class MemoryServiceTest {

    @Autowired
    private MemoryService memoryService;

    @Autowired
    private AgentMemoryRepository agentMemoryRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private UUID organizationId;
    private UUID agentId;
    private final MemorySubjectRef visitor = MemorySubjectRef.webVisitor("visitor-" + UUID.randomUUID());

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Memory Test Org " + UUID.randomUUID());
        organization.setSlug("memory-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Memory Test Agent");
        agent.setSystemPrompt("You are a helpful assistant.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();
    }

    @Test
    void savingANewFactCreatesARowWithNoPreviousValue() {
        MemoryUpsertResult result = memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");

        assertThat(result.created()).isTrue();
        assertThat(result.previousValue()).isNull();
        assertThat(result.memory().getValue()).isEqualTo("80 lakh");
        assertThat(result.memory().getOrganizationId()).isEqualTo(organizationId);
        assertThat(result.memory().getSource()).isEqualTo(MemorySource.CONVERSATION);
        assertThat(result.memory().getConfidence()).isEqualTo(MemoryConfidence.HIGH);
    }

    @Test
    void savingTheSameKeyAgainUpdatesInPlaceRatherThanCreatingADuplicate() {
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");

        MemoryUpsertResult result = memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "1 Cr");

        assertThat(result.created()).isFalse();
        assertThat(result.previousValue()).isEqualTo("80 lakh");
        assertThat(result.memory().getValue()).isEqualTo("1 Cr");
        List<AgentMemory> all = agentMemoryRepository.findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(
                agentId, visitor.subjectType(), visitor.subjectId());
        assertThat(all).hasSize(1); // never a second row for the same key -- see the update strategy Javadoc
        assertThat(all.get(0).getValue()).isEqualTo("1 Cr");
    }

    @Test
    void differentKeysForTheSameSubjectCoexistIndependently() {
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "location", "Gurgaon");

        List<AgentMemory> all = memoryService.retrieveForSubject(agentId, visitor);
        assertThat(all).hasSize(2);
    }

    @Test
    void theSameKeyUnderADifferentMemoryTypeIsAnIndependentFact() {
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "type", "3BHK");
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.REQUIREMENT, "type", "must have parking");

        assertThat(memoryService.retrieveForSubject(agentId, visitor)).hasSize(2);
    }

    @Test
    void twoDifferentSubjectsForTheSameAgentDoNotShareMemory() {
        MemorySubjectRef otherVisitor = MemorySubjectRef.webVisitor("visitor-" + UUID.randomUUID());
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");
        memoryService.saveMemory(organizationId, agentId, otherVisitor, MemoryType.PREFERENCE, "budget", "50 lakh");

        assertThat(memoryService.retrieveForSubject(agentId, visitor)).extracting(AgentMemory::getValue).containsExactly("80 lakh");
        assertThat(memoryService.retrieveForSubject(agentId, otherVisitor)).extracting(AgentMemory::getValue).containsExactly("50 lakh");
    }

    @Test
    void deletingOneFactByKeyRemovesOnlyThatFact() {
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "location", "Gurgaon");

        int deleted = memoryService.deleteMemory(agentId, visitor, MemoryType.PREFERENCE, "budget");

        assertThat(deleted).isEqualTo(1);
        List<AgentMemory> remaining = memoryService.retrieveForSubject(agentId, visitor);
        assertThat(remaining).hasSize(1);
        assertThat(remaining.get(0).getKey()).isEqualTo("location");
    }

    @Test
    void deletingANonExistentFactReportsZeroRatherThanThrowing() {
        int deleted = memoryService.deleteMemory(agentId, visitor, MemoryType.PREFERENCE, "budget");

        assertThat(deleted).isZero();
    }

    @Test
    void deleteAllRemovesEveryFactForThatSubjectOnly() {
        MemorySubjectRef otherVisitor = MemorySubjectRef.webVisitor("visitor-" + UUID.randomUUID());
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", "80 lakh");
        memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "location", "Gurgaon");
        memoryService.saveMemory(organizationId, agentId, otherVisitor, MemoryType.PREFERENCE, "budget", "50 lakh");

        int deleted = memoryService.deleteAllMemory(agentId, visitor);

        assertThat(deleted).isEqualTo(2);
        assertThat(memoryService.retrieveForSubject(agentId, visitor)).isEmpty();
        assertThat(memoryService.retrieveForSubject(agentId, otherVisitor)).hasSize(1);
    }

    @Test
    void blankKeyOrValueIsRejected() {
        assertThatThrownBy(() -> memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "  ", "80 lakh"))
                .isInstanceOf(MemoryValidationException.class);
        assertThatThrownBy(() -> memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "budget", " "))
                .isInstanceOf(MemoryValidationException.class);
    }

    @Test
    void anOverlongValueIsRejectedRatherThanSilentlyTruncated() {
        String tooLong = "x".repeat(1001);

        assertThatThrownBy(() -> memoryService.saveMemory(organizationId, agentId, visitor, MemoryType.PREFERENCE, "notes", tooLong))
                .isInstanceOf(MemoryValidationException.class);
    }
}
