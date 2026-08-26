package com.aiagent.platform.trace;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.tool.TraceStepRecord;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

/**
 * Plain unit test (no Spring context, no real DB) proving {@link TraceRecorder}'s hard
 * "never breaks the customer-facing request" guarantee -- every repository call is mocked to
 * throw, and every public method is asserted to swallow it silently (see the class Javadoc's
 * "logged and swallowed, never rethrown" contract). {@link TracePlatformApiTest} covers the
 * happy path against a real DB; this covers the failure path a real DB can't easily simulate.
 */
class TraceRecorderFailureToleranceTest {

    private AgentTraceRepository traceRepository;
    private AgentTraceStepRepository stepRepository;
    private TraceRecorder recorder;

    @BeforeEach
    void setUp() {
        traceRepository = mock(AgentTraceRepository.class);
        stepRepository = mock(AgentTraceStepRepository.class);
        LlmPricingService pricingService = mock(LlmPricingService.class);
        TraceRedactor redactor = new TraceRedactor(tools.jackson.databind.json.JsonMapper.builder().build());
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus status = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(status);
        when(traceRepository.save(any())).thenThrow(new DataAccessResourceFailureException("db is down"));
        when(stepRepository.save(any())).thenThrow(new DataAccessResourceFailureException("db is down"));
        when(stepRepository.countByTraceId(any())).thenThrow(new DataAccessResourceFailureException("db is down"));
        when(traceRepository.findById(any())).thenThrow(new DataAccessResourceFailureException("db is down"));

        recorder = new TraceRecorder(traceRepository, stepRepository, redactor, pricingService, transactionManager);
    }

    @Test
    void startTraceReturnsNullInsteadOfThrowingWhenPersistenceFails() {
        assertThatCode(() -> {
            UUID traceId = recorder.startTrace(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), ConversationChannel.WEB,
                    AgentTraceExecutionType.CHAT, null);
            org.assertj.core.api.Assertions.assertThat(traceId).isNull();
        }).doesNotThrowAnyException();
    }

    @Test
    void recordStepNeverThrowsWhenPersistenceFails() {
        assertThatCode(() -> recorder.recordStep(UUID.randomUUID(), TraceStepType.REQUEST, "x", true, 0, "in", "out", null))
                .doesNotThrowAnyException();
    }

    @Test
    void recordRuntimeStepsNeverThrowsWhenPersistenceFails() {
        List<TraceStepRecord> steps = List.of(TraceStepRecord.llmCall(true, 10, null, "claude-sonnet-5", 10, 5, null, null, null));
        assertThatCode(() -> recorder.recordRuntimeSteps(UUID.randomUUID(), steps)).doesNotThrowAnyException();
    }

    @Test
    void finalizeTraceNeverThrowsWhenPersistenceFails() {
        assertThatCode(() -> recorder.finalizeTrace(UUID.randomUUID(), AgentTraceStatus.COMPLETED, null, null))
                .doesNotThrowAnyException();
    }

    @Test
    void everyMethodIsANoOpWhenTraceIdIsNull() {
        assertThatCode(() -> {
            recorder.recordStep(null, TraceStepType.REQUEST, "x", true, 0, null, null, null);
            recorder.recordRuntimeSteps(null, List.of(TraceStepRecord.llmCall(true, 1, null, "m", 1, 1, null, null, null)));
            recorder.finalizeTrace(null, AgentTraceStatus.COMPLETED, null, null);
        }).doesNotThrowAnyException();
    }
}
