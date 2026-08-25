package com.aiagent.platform.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.knowledge.RetrievalService;
import com.aiagent.platform.knowledge.RetrievedChunkContext;
import com.aiagent.platform.knowledge.RetrievedContext;
import com.aiagent.platform.knowledge.RetrievedSource;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.memory.AgentMemory;
import com.aiagent.platform.memory.MemoryContext;
import com.aiagent.platform.memory.MemoryRetrievalService;
import com.aiagent.platform.memory.MemoryType;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Plain unit test -- no Spring context, no database. The "context management layer" the phase's
 * spec asks for: proves history stays bounded by the configured message count, memory/knowledge
 * retrieval failures degrade to {@code null} rather than failing the whole turn, and an empty
 * result from either subsystem produces no context block (never an empty-but-present section).
 */
class ConversationContextBuilderTest {

    private final ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
    private final MemoryRetrievalService memoryRetrievalService = mock(MemoryRetrievalService.class);
    private final RetrievalService retrievalService = mock(RetrievalService.class);

    private ConversationContextBuilder builder(int maxHistoryMessages) {
        return new ConversationContextBuilder(conversationMessageRepository, memoryRetrievalService, retrievalService, maxHistoryMessages);
    }

    private Agent agent() {
        Agent agent = new Agent();
        ReflectionTestUtils.setField(agent, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(agent, "organizationId", UUID.randomUUID());
        return agent;
    }

    private Conversation conversation(String visitorId) {
        Conversation conversation = new Conversation();
        ReflectionTestUtils.setField(conversation, "id", UUID.randomUUID());
        conversation.setVisitorId(visitorId);
        return conversation;
    }

    private ConversationMessage message(ConversationMessageRole role, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    @Test
    void loadHistoryRequestsAtMostTheConfiguredMaxHistoryMessages() {
        UUID conversationId = UUID.randomUUID();
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberDesc(any(), any())).thenReturn(List.of());

        builder(7).loadHistory(conversationId);

        verify(conversationMessageRepository)
                .findByConversationIdOrderBySequenceNumberDesc(conversationId, PageRequest.of(0, 7));
    }

    @Test
    void loadHistoryReturnsMessagesInChronologicalOrderEvenThoughTheRepositoryReturnsThemDescending() {
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberDesc(any(), any()))
                .thenReturn(List.of(
                        message(ConversationMessageRole.ASSISTANT, "newest"),
                        message(ConversationMessageRole.USER, "oldest")));

        List<LlmMessage> history = builder(20).loadHistory(UUID.randomUUID());

        assertThat(history).extracting(LlmMessage::content).containsExactly("oldest", "newest");
    }

    @Test
    void buildMemoryContextReturnsNullWhenNothingIsStored() {
        Agent agent = agent();
        Conversation conversation = conversation("visitor-1");
        when(memoryRetrievalService.retrieve(any(), any())).thenReturn(MemoryContext.empty());

        String memoryContext = builder(20).buildMemoryContext(agent, conversation);

        assertThat(memoryContext).isNull();
    }

    @Test
    void buildMemoryContextReturnsAFormattedBlockWhenMemoryExists() {
        Agent agent = agent();
        Conversation conversation = conversation("visitor-1");
        AgentMemory memory = new AgentMemory();
        memory.setMemoryType(MemoryType.PREFERENCE);
        memory.setKey("budget");
        memory.setValue("80 lakh");
        when(memoryRetrievalService.retrieve(any(), any())).thenReturn(new MemoryContext(List.of(memory)));

        String memoryContext = builder(20).buildMemoryContext(agent, conversation);

        assertThat(memoryContext).contains("budget", "80 lakh");
    }

    @Test
    void buildMemoryContextDegradesToNullOnFailureRatherThanPropagating() {
        Agent agent = agent();
        Conversation conversation = conversation("visitor-1");
        when(memoryRetrievalService.retrieve(any(), any())).thenThrow(new RuntimeException("db unreachable"));

        String memoryContext = builder(20).buildMemoryContext(agent, conversation);

        assertThat(memoryContext).isNull();
    }

    @Test
    void buildKnowledgeContextReturnsNullWhenNothingIsRetrieved() {
        Agent agent = agent();
        when(retrievalService.retrieve(any(), any(), any())).thenReturn(RetrievedContext.empty());

        String knowledgeContext = builder(20).buildKnowledgeContext(agent, "what is your refund policy?");

        assertThat(knowledgeContext).isNull();
    }

    @Test
    void buildKnowledgeContextReturnsAFormattedBlockWhenChunksAreRetrieved() {
        Agent agent = agent();
        RetrievedContext context = new RetrievedContext(
                List.of(new RetrievedChunkContext("Refunds within 30 days.", new RetrievedSource(UUID.randomUUID(), "policy.pdf", 1))));
        when(retrievalService.retrieve(any(), any(), any())).thenReturn(context);

        String knowledgeContext = builder(20).buildKnowledgeContext(agent, "what is your refund policy?");

        assertThat(knowledgeContext).contains("Refunds within 30 days.", "policy.pdf");
    }

    @Test
    void buildKnowledgeContextDegradesToNullOnFailureRatherThanPropagating() {
        Agent agent = agent();
        when(retrievalService.retrieve(any(), any(), any())).thenThrow(new RuntimeException("embedding provider unreachable"));

        String knowledgeContext = builder(20).buildKnowledgeContext(agent, "hello");

        assertThat(knowledgeContext).isNull();
    }

    @Test
    void memoryAndKnowledgeContextAreBuiltIndependentlyAndStayTextuallySeparate() {
        Agent agent = agent();
        Conversation conversation = conversation("visitor-1");
        AgentMemory memory = new AgentMemory();
        memory.setMemoryType(MemoryType.PREFERENCE);
        memory.setKey("location");
        memory.setValue("Gurgaon");
        when(memoryRetrievalService.retrieve(any(), any())).thenReturn(new MemoryContext(List.of(memory)));
        RetrievedContext knowledge = new RetrievedContext(
                List.of(new RetrievedChunkContext("3BHK units start at 80L.", new RetrievedSource(UUID.randomUUID(), "listings.pdf", null))));
        when(retrievalService.retrieve(any(), any(), any())).thenReturn(knowledge);
        ConversationContextBuilder builder = builder(20);

        String memoryContext = builder.buildMemoryContext(agent, conversation);
        String knowledgeContext = builder.buildKnowledgeContext(agent, "suitable properties?");

        // Neither block is nested inside the other -- LlmUsageGuard places each under its own labeled section.
        assertThat(memoryContext).doesNotContain("3BHK units start at 80L.");
        assertThat(knowledgeContext).doesNotContain("Gurgaon");
    }
}
