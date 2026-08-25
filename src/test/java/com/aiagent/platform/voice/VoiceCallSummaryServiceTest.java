package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.llm.LlmUsageGuard;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Covers the phase's "if a summary requires another LLM call, it must go through LlmUsageGuard and be bounded" and "disabled by default" requirements. */
class VoiceCallSummaryServiceTest {

    private ConversationMessage message(ConversationMessageRole role, String content) {
        ConversationMessage message = new ConversationMessage();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    @Test
    void disabledByDefaultReturnsEmptyAndNeverCallsLlmUsageGuard() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);
        VoiceCallSummaryService service = new VoiceCallSummaryService(false, conversationMessageRepository, llmUsageGuard);

        var result = service.summarize(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        assertThat(result).isEmpty();
        verifyNoInteractions(conversationMessageRepository, llmUsageGuard);
    }

    @Test
    void whenEnabledAndTranscriptExistsReturnsTheModelsSummaryText() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversationId))
                .thenReturn(List.of(message(ConversationMessageRole.USER, "I need to book an appointment"),
                        message(ConversationMessageRole.ASSISTANT, "Sure, how about Tuesday at 10am?")));
        when(llmUsageGuard.executeCompletion(eq(organizationId), eq(agentId), anyList()))
                .thenReturn(new LlmCompletionResponse("Caller booked a Tuesday 10am appointment. No follow-up needed.",
                        LlmProviderType.ANTHROPIC, "claude-sonnet-5", 50, 20, 70, Map.of()));

        var result = new VoiceCallSummaryService(true, conversationMessageRepository, llmUsageGuard)
                .summarize(organizationId, agentId, conversationId);

        assertThat(result).contains("Caller booked a Tuesday 10am appointment. No follow-up needed.");
    }

    @Test
    void whenEnabledButTheConversationHasNoMessagesReturnsEmptyWithoutCallingTheLlm() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);
        UUID conversationId = UUID.randomUUID();
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversationId)).thenReturn(List.of());

        var result = new VoiceCallSummaryService(true, conversationMessageRepository, llmUsageGuard)
                .summarize(UUID.randomUUID(), UUID.randomUUID(), conversationId);

        assertThat(result).isEmpty();
        verifyNoInteractions(llmUsageGuard);
    }

    @Test
    void aNullConversationIdReturnsEmptyEvenWhenEnabled() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);

        var result = new VoiceCallSummaryService(true, conversationMessageRepository, llmUsageGuard)
                .summarize(UUID.randomUUID(), UUID.randomUUID(), null);

        assertThat(result).isEmpty();
        verifyNoInteractions(conversationMessageRepository, llmUsageGuard);
    }

    @Test
    void aProviderOrQuotaFailureIsCaughtAndReturnsEmptyRatherThanPropagating() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);
        UUID conversationId = UUID.randomUUID();
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversationId))
                .thenReturn(List.of(message(ConversationMessageRole.USER, "Hello")));
        when(llmUsageGuard.executeCompletion(any(), any(), anyList())).thenThrow(new RuntimeException("quota exceeded"));

        var result = new VoiceCallSummaryService(true, conversationMessageRepository, llmUsageGuard)
                .summarize(UUID.randomUUID(), UUID.randomUUID(), conversationId);

        assertThat(result).isEmpty();
    }

    @Test
    void theTranscriptSentToTheModelNeverExceedsTheBoundedMessageCount() {
        ConversationMessageRepository conversationMessageRepository = mock(ConversationMessageRepository.class);
        LlmUsageGuard llmUsageGuard = mock(LlmUsageGuard.class);
        UUID conversationId = UUID.randomUUID();
        List<ConversationMessage> manyMessages = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            manyMessages.add(message(i % 2 == 0 ? ConversationMessageRole.USER : ConversationMessageRole.ASSISTANT, "message number " + i));
        }
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversationId)).thenReturn(manyMessages);
        when(llmUsageGuard.executeCompletion(any(), any(), anyList()))
                .thenReturn(new LlmCompletionResponse("summary", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 10, 20, Map.of()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LlmMessage>> captor = ArgumentCaptor.forClass(List.class);

        new VoiceCallSummaryService(true, conversationMessageRepository, llmUsageGuard)
                .summarize(UUID.randomUUID(), UUID.randomUUID(), conversationId);

        verify(llmUsageGuard).executeCompletion(any(), any(), captor.capture());
        String promptSent = captor.getValue().get(0).content();
        // Only the last 30 of 100 messages should appear -- earlier ones are dropped, not truncated mid-line.
        assertThat(promptSent).doesNotContain("message number 0\n").contains("message number 99");
    }
}
