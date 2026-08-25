package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.dto.ChatState;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Unit-level coverage of {@link VoiceChatService#handleTurn} -- the "Channel Adapter" translating
 * an unmodified {@code ChatService.ChatResult} into a {@link VoiceTurnOutcome}. Exercised with
 * mocks rather than a full LLM tool-calling round trip (see {@code VoiceInboundCallTest} for the
 * real end-to-end HTTP/LLM path); this is a deliberate scope decision to verify the adapter's own
 * branching logic -- including the {@link PendingTransferRegistry} handoff from {@code
 * TransferToHumanTool} -- without needing to simulate an entire Anthropic tool-use conversation.
 */
class VoiceChatServiceTest {

    private VoiceChatService service(ChatService chatService, TextToSpeechProvider ttsProvider, PendingTransferRegistry registry) {
        ConversationRepository conversationRepository = mock(ConversationRepository.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        return new VoiceChatService(conversationRepository, chatService, ttsProvider, registry, transactionManager);
    }

    @Test
    void aCompletedTurnSpeaksTheTtsPreparedAssistantReply() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProvider ttsProvider = mock(TextToSpeechProvider.class);
        UUID conversationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        ConversationMessage assistantMessage = new ConversationMessage();
        assistantMessage.setRole(ConversationMessageRole.ASSISTANT);
        assistantMessage.setContent("**Sure**, I can help with that.");
        when(chatService.sendMessage(agentId, conversationId, "Hello")).thenReturn(ChatService.ChatResult.completed(conversationId, assistantMessage));
        when(ttsProvider.prepareForSpeech("**Sure**, I can help with that.")).thenReturn("Sure, I can help with that.");

        VoiceTurnOutcome outcome = service(chatService, ttsProvider, new PendingTransferRegistry())
                .handleTurn(agentId, conversationId, "Hello", "fallback");

        assertThat(outcome.kind()).isEqualTo(VoiceTurnOutcome.Kind.CONTINUE);
        assertThat(outcome.speechText()).isEqualTo("Sure, I can help with that.");
    }

    @Test
    void anApprovalRequiredTurnWaitsRatherThanEndingTheCall() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProvider ttsProvider = mock(TextToSpeechProvider.class);
        UUID conversationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        when(chatService.sendMessage(eq(agentId), eq(conversationId), any()))
                .thenReturn(ChatService.ChatResult.approvalRequired(conversationId, approvalId, "Let me check on that for you."));

        VoiceTurnOutcome outcome = service(chatService, ttsProvider, new PendingTransferRegistry())
                .handleTurn(agentId, conversationId, "Please cancel my order", "fallback");

        assertThat(outcome.kind()).isEqualTo(VoiceTurnOutcome.Kind.WAITING_FOR_APPROVAL);
        assertThat(outcome.approvalId()).isEqualTo(approvalId);
        assertThat(outcome.speechText()).isEqualTo("Let me check on that for you.");
    }

    @Test
    void aFailedTurnStillSpeaksTheSafeMessageRatherThanEndingTheCall() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProvider ttsProvider = mock(TextToSpeechProvider.class);
        UUID conversationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        when(chatService.sendMessage(eq(agentId), eq(conversationId), any()))
                .thenReturn(new ChatService.ChatResult(conversationId, ChatState.FAILED, null, null, "Something went wrong, please try again.", null));
        when(ttsProvider.prepareForSpeech("Something went wrong, please try again.")).thenReturn("Something went wrong, please try again.");

        VoiceTurnOutcome outcome = service(chatService, ttsProvider, new PendingTransferRegistry())
                .handleTurn(agentId, conversationId, "What's my balance", "fallback");

        assertThat(outcome.kind()).isEqualTo(VoiceTurnOutcome.Kind.CONTINUE);
        assertThat(outcome.speechText()).isEqualTo("Something went wrong, please try again.");
    }

    @Test
    void aPendingTransferSignalTakesPriorityOverTheChatResultAndClearsTheRegistryEntry() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProvider ttsProvider = mock(TextToSpeechProvider.class);
        PendingTransferRegistry registry = new PendingTransferRegistry();
        UUID conversationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        ConversationMessage assistantMessage = new ConversationMessage();
        assistantMessage.setRole(ConversationMessageRole.ASSISTANT);
        assistantMessage.setContent("Sure, transferring you now.");
        when(chatService.sendMessage(eq(agentId), eq(conversationId), any())).thenAnswer(invocation -> {
            // Simulates TransferToHumanTool running on ToolExecutor's virtual thread DURING this call.
            registry.requestTransfer(conversationId, "Customer asked for a human");
            return ChatService.ChatResult.completed(conversationId, assistantMessage);
        });
        when(ttsProvider.prepareForSpeech(any())).thenReturn("Sure, transferring you now.");

        VoiceTurnOutcome outcome = service(chatService, ttsProvider, registry).handleTurn(agentId, conversationId, "I want a human", "fallback");

        assertThat(outcome.kind()).isEqualTo(VoiceTurnOutcome.Kind.TRANSFER);
        assertThat(outcome.transferReason()).isEqualTo("Customer asked for a human");
        assertThat(registry.consume(conversationId)).isEmpty(); // consumed, never leaks into a later turn
    }

    @Test
    void anUnexpectedExceptionFromChatServiceDegradesToAGracefulEndCallRatherThanPropagating() {
        ChatService chatService = mock(ChatService.class);
        TextToSpeechProvider ttsProvider = mock(TextToSpeechProvider.class);
        UUID conversationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        when(chatService.sendMessage(eq(agentId), eq(conversationId), any())).thenThrow(new RuntimeException("boom"));

        VoiceTurnOutcome outcome = service(chatService, ttsProvider, new PendingTransferRegistry())
                .handleTurn(agentId, conversationId, "Hello", "A custom fallback message.");

        assertThat(outcome.kind()).isEqualTo(VoiceTurnOutcome.Kind.END_CALL);
        assertThat(outcome.speechText()).isEqualTo("A custom fallback message.");
    }
}
