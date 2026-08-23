package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class ConversationRepositoryTest {

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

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

    private Conversation persistConversation(Organization organization, Agent agent) {
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organization.getId());
        conversation.setAgentId(agent.getId());
        conversation.setVisitorId(UUID.randomUUID().toString());
        conversation.setStatus(ConversationStatus.ACTIVE);
        return conversationRepository.saveAndFlush(conversation);
    }

    private ConversationMessage persistMessage(UUID conversationId, ConversationMessageRole role, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        return conversationMessageRepository.saveAndFlush(message);
    }

    @Test
    void findByIdAndAgentIdOnlyMatchesTheOwningAgent() {
        Organization organization = persistOrganization("conv-repo-a");
        Agent agentA = persistAgent(organization.getId());
        Agent agentB = persistAgent(organization.getId());
        Conversation conversation = persistConversation(organization, agentA);

        assertThat(conversationRepository.findByIdAndAgentId(conversation.getId(), agentA.getId())).isPresent();
        assertThat(conversationRepository.findByIdAndAgentId(conversation.getId(), agentB.getId())).isEmpty();
    }

    @Test
    void tenantAndAgentScopingRejectsCrossOrganizationLookup() {
        Organization organizationA = persistOrganization("conv-repo-b");
        Organization organizationB = persistOrganization("conv-repo-c");
        Agent agentInA = persistAgent(organizationA.getId());
        Agent agentInB = persistAgent(organizationB.getId());
        Conversation conversationInA = persistConversation(organizationA, agentInA);

        // conversation exists, but scoping by a DIFFERENT agent (even one in a different org) finds nothing
        assertThat(conversationRepository.findByIdAndAgentId(conversationInA.getId(), agentInB.getId())).isEmpty();
        // and organization_id was correctly denormalized onto the conversation itself
        assertThat(conversationInA.getOrganizationId()).isEqualTo(organizationA.getId());
    }

    @Test
    void messagesAreListedInDeterministicChronologicalOrder() {
        Organization organization = persistOrganization("conv-repo-d");
        Agent agent = persistAgent(organization.getId());
        Conversation conversation = persistConversation(organization, agent);

        ConversationMessage first = persistMessage(conversation.getId(), ConversationMessageRole.USER, "first");
        ConversationMessage second = persistMessage(conversation.getId(), ConversationMessageRole.ASSISTANT, "second");
        ConversationMessage third = persistMessage(conversation.getId(), ConversationMessageRole.USER, "third");

        List<ConversationMessage> ordered =
                conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversation.getId());

        assertThat(ordered).extracting(ConversationMessage::getId)
                .containsExactly(first.getId(), second.getId(), third.getId());
    }

    @Test
    void mostRecentMessagesQueryReturnsNewestFirstAndRespectsLimit() {
        Organization organization = persistOrganization("conv-repo-e");
        Agent agent = persistAgent(organization.getId());
        Conversation conversation = persistConversation(organization, agent);

        persistMessage(conversation.getId(), ConversationMessageRole.USER, "m1");
        persistMessage(conversation.getId(), ConversationMessageRole.ASSISTANT, "m2");
        ConversationMessage third = persistMessage(conversation.getId(), ConversationMessageRole.USER, "m3");
        ConversationMessage fourth = persistMessage(conversation.getId(), ConversationMessageRole.ASSISTANT, "m4");

        List<ConversationMessage> recentTwo = conversationMessageRepository
                .findByConversationIdOrderBySequenceNumberDesc(conversation.getId(), PageRequest.of(0, 2));

        assertThat(recentTwo).extracting(ConversationMessage::getId)
                .containsExactly(fourth.getId(), third.getId());
    }
}
