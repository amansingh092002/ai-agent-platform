package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves {@link InstagramChatService}'s conversation-identity contract -- the same customer's
 * repeated Instagram messages resolve to the SAME conversation (stable, {@code
 * "instagram:" + externalUserId}-derived, never merged by anything else), and {@link
 * InstagramChatService#handleInboundMessage} forwards to the exact same {@link
 * ChatService#sendMessage} every other channel uses, dispatching the correct outbound text for
 * every {@link ChatState}, and never throwing even when the downstream pipeline fails. Mirrors
 * {@code WhatsAppChatService}'s identical contract.
 */
@SpringBootTest
@Transactional
class InstagramChatServiceTest {

    @Autowired
    private InstagramChatService instagramChatService;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @MockitoBean
    private ChatService chatService;

    @MockitoBean
    private InstagramOutboundDispatcher outboundDispatcher;

    private UUID organizationId;
    private UUID agentId;

    private void setUpOrgAndAgent() {
        Organization organization = new Organization();
        organization.setName("Instagram Chat Test Org " + UUID.randomUUID());
        organization.setSlug("ig-chat-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.saveAndFlush(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Instagram Chat Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.saveAndFlush(agent).getId();
    }

    @Test
    void aFirstMessageFromANewInstagramUserCreatesANewConversationWithADeterministicVisitorId() {
        setUpOrgAndAgent();

        Conversation conversation = instagramChatService.resolveOrCreateConversation(organizationId, agentId, "customer-igsid-1");

        assertThat(conversation.getVisitorId()).isEqualTo("instagram:customer-igsid-1");
        assertThat(conversation.getChannel()).isEqualTo(ConversationChannel.INSTAGRAM);
        assertThat(conversation.getOrganizationId()).isEqualTo(organizationId);
    }

    @Test
    void aSecondMessageFromTheSameInstagramUserResolvesToTheSameConversationNeverCreatingASecondOne() {
        setUpOrgAndAgent();

        Conversation first = instagramChatService.resolveOrCreateConversation(organizationId, agentId, "customer-igsid-2");
        Conversation second = instagramChatService.resolveOrCreateConversation(organizationId, agentId, "customer-igsid-2");

        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void aDifferentInstagramUserNeverResolvesToAnotherCustomersConversation() {
        setUpOrgAndAgent();

        Conversation customerA = instagramChatService.resolveOrCreateConversation(organizationId, agentId, "customer-igsid-A");
        Conversation customerB = instagramChatService.resolveOrCreateConversation(organizationId, agentId, "customer-igsid-B");

        assertThat(customerA.getId()).isNotEqualTo(customerB.getId());
    }

    @Test
    void handleInboundMessageForwardsToTheRealChatServiceAndDispatchesTheCompletedResponse() {
        setUpOrgAndAgent();
        ConversationMessage assistantMessage = new ConversationMessage();
        assistantMessage.setContent("Sure, here are our hours.");
        ChatService.ChatResult result = ChatService.ChatResult.completed(UUID.randomUUID(), assistantMessage);
        when(chatService.sendMessage(eq(agentId), any(), eq("What are your hours?"), eq(false))).thenReturn(result);

        instagramChatService.handleInboundMessage(organizationId, agentId, "customer-igsid-3", "What are your hours?");

        verify(outboundDispatcher).dispatchFinalResponse(any(Conversation.class), eq("Sure, here are our hours."));
    }

    @Test
    void handleInboundMessageDispatchesTheSafeMessageWhenApprovalIsRequired() {
        setUpOrgAndAgent();
        ChatService.ChatResult result =
                ChatService.ChatResult.approvalRequired(UUID.randomUUID(), UUID.randomUUID(), "Your request has been sent for confirmation.");
        when(chatService.sendMessage(eq(agentId), any(), any(), eq(false))).thenReturn(result);

        instagramChatService.handleInboundMessage(organizationId, agentId, "customer-igsid-4", "Book me an appointment");

        verify(outboundDispatcher).dispatchFinalResponse(any(Conversation.class), eq("Your request has been sent for confirmation."));
    }

    @Test
    void handleInboundMessageNeverThrowsWhenTheDownstreamPipelineFails() {
        setUpOrgAndAgent();
        when(chatService.sendMessage(any(), any(), any(), eq(false))).thenThrow(new RuntimeException("boom"));

        instagramChatService.handleInboundMessage(organizationId, agentId, "customer-igsid-5", "hello");

        verify(outboundDispatcher, never()).dispatchFinalResponse(any(), any());
    }
}
