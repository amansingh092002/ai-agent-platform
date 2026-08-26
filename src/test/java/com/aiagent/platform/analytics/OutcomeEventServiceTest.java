package com.aiagent.platform.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test (no Spring context, no real DB) proving {@link OutcomeEventService}'s hard
 * "never breaks the core business action" guarantee -- the repository is mocked to throw, and
 * {@link OutcomeEventService#record} is asserted to swallow it silently (mirrors {@code
 * TraceRecorderFailureToleranceTest}'s identical pattern/reasoning). Also covers channel
 * resolution (explicit vs. derived-from-conversationId vs. unknown) and metadata serialization.
 */
class OutcomeEventServiceTest {

    private OutcomeEventRepository repository;
    private ConversationRepository conversationRepository;
    private OutcomeEventService service;

    @BeforeEach
    void setUp() {
        repository = mock(OutcomeEventRepository.class);
        conversationRepository = mock(ConversationRepository.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        service = new OutcomeEventService(repository, conversationRepository, JsonMapper.builder().build(), transactionManager);
    }

    @Test
    void recordNeverThrowsWhenPersistenceFails() {
        doThrow(new DataAccessResourceFailureException("db is down"))
                .when(repository).insertIfAbsent(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());

        assertThatCode(() -> service.record(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS,
                OutcomeSourceType.LEAD, UUID.randomUUID(), null))
                .doesNotThrowAnyException();
    }

    @Test
    void anExplicitlyProvidedChannelIsUsedWithoutAnyConversationLookup() {
        UUID conversationId = UUID.randomUUID();
        service.record(
                UUID.randomUUID(), UUID.randomUUID(), conversationId, ConversationChannel.VOICE, OutcomeType.CALL_COMPLETED, OutcomeStatus.SUCCESS,
                OutcomeSourceType.VOICE_SESSION, UUID.randomUUID(), null);

        verify(repository).insertIfAbsent(any(), any(), eq(conversationId), eq("VOICE"), eq("CALL_COMPLETED"), eq("SUCCESS"), eq("VOICE_SESSION"), any(), any(), isNull());
        verify(conversationRepository, never()).findById(any());
    }

    @Test
    void aMissingChannelIsResolvedFromTheConversation() {
        UUID conversationId = UUID.randomUUID();
        Conversation conversation = new Conversation();
        conversation.setChannel(ConversationChannel.WHATSAPP);
        when(conversationRepository.findById(conversationId)).thenReturn(Optional.of(conversation));

        service.record(
                UUID.randomUUID(), UUID.randomUUID(), conversationId, OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD,
                UUID.randomUUID(), null);

        verify(repository).insertIfAbsent(any(), any(), eq(conversationId), eq("WHATSAPP"), any(), any(), any(), any(), any(), isNull());
    }

    @Test
    void anUnresolvableConversationLeavesTheChannelNullRatherThanGuessing() {
        UUID conversationId = UUID.randomUUID();
        when(conversationRepository.findById(conversationId)).thenReturn(Optional.empty());

        service.record(
                UUID.randomUUID(), UUID.randomUUID(), conversationId, OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, OutcomeSourceType.LEAD,
                UUID.randomUUID(), null);

        verify(repository).insertIfAbsent(any(), any(), eq(conversationId), isNull(), any(), any(), any(), any(), any(), isNull());
    }

    @Test
    void metadataIsSerializedToJsonWhenProvided() {
        service.record(
                UUID.randomUUID(), UUID.randomUUID(), null, ConversationChannel.WEB, OutcomeType.LEAD_QUALIFIED, OutcomeStatus.SUCCESS,
                OutcomeSourceType.LEAD, UUID.randomUUID(), Map.of("previousStatus", "NEW"));

        org.mockito.ArgumentCaptor<String> jsonCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(repository).insertIfAbsent(any(), any(), any(), any(), any(), any(), any(), any(), any(), jsonCaptor.capture());
        assertThat(jsonCaptor.getValue()).contains("previousStatus").contains("NEW");
    }
}
