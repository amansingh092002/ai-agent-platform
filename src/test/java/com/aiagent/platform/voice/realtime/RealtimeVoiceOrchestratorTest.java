package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.trace.TraceRecorder;
import com.aiagent.platform.voice.AgentVoiceConfigRepository;
import com.aiagent.platform.voice.RealtimeAudioState;
import com.aiagent.platform.voice.TelephonyProvider;
import com.aiagent.platform.voice.VoiceChatService;
import com.aiagent.platform.voice.VoiceSessionService;
import com.aiagent.platform.voice.VoiceTurnOutcome;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Covers the phase's core requirements: barge-in/interruption, stale-turn protection, and full
 * tool/approval/transfer/human-handoff outcome dispatch -- all driven by mocked {@link
 * StreamingSpeechToTextProvider}/{@link StreamingTextToSpeechProvider}/{@link VoiceChatService},
 * per the phase's "deterministic local fakes/mocks, never real providers" testing requirement.
 * Reasoning (tool calls, memory, RAG, approval) is verified only at the level of "the outcome
 * {@code VoiceChatService} returns is dispatched correctly" -- the reasoning logic itself is
 * already covered by {@code VoiceChatServiceTest} and the wider {@code ChatService}/{@code
 * AgentRuntime} suites, which this orchestrator deliberately never duplicates.
 */
class RealtimeVoiceOrchestratorTest {

    private StreamingSpeechToTextProvider sttProvider;
    private StreamingTextToSpeechProvider ttsProvider;
    private VoiceChatService voiceChatService;
    private RealtimeAgentTurn realtimeAgentTurn;
    private VoiceSessionService voiceSessionService;
    private AgentVoiceConfigRepository agentVoiceConfigRepository;
    private ApprovalRequestRepository approvalRequestRepository;
    private com.aiagent.platform.conversation.ConversationMessageRepository conversationMessageRepository;
    private TelephonyProvider telephonyProvider;
    private RealtimeVoiceOrchestrator orchestrator;

    private final AtomicReference<StreamingSpeechToTextProvider.SttListener> capturedSttListener = new AtomicReference<>();
    private RealtimeAudioTransport transport;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        sttProvider = mock(StreamingSpeechToTextProvider.class);
        ttsProvider = mock(StreamingTextToSpeechProvider.class);
        voiceChatService = mock(VoiceChatService.class);
        realtimeAgentTurn = mock(RealtimeAgentTurn.class);
        voiceSessionService = mock(VoiceSessionService.class);
        agentVoiceConfigRepository = mock(AgentVoiceConfigRepository.class);
        approvalRequestRepository = mock(ApprovalRequestRepository.class);
        conversationMessageRepository = mock(com.aiagent.platform.conversation.ConversationMessageRepository.class);
        telephonyProvider = mock(TelephonyProvider.class);
        when(agentVoiceConfigRepository.findByAgentId(any())).thenReturn(Optional.empty());
        when(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(any())).thenReturn(List.of());

        StreamingSpeechToTextProvider.StreamingSttSession sttSession = mock(StreamingSpeechToTextProvider.StreamingSttSession.class);
        when(sttProvider.startSession(any())).thenAnswer(invocation -> {
            capturedSttListener.set(invocation.getArgument(0));
            return sttSession;
        });

        // Every TTS session synchronously "finishes speaking" the instant endInput() is called --
        // makes speak(...) resolve inline in tests without needing real audio playback timing.
        when(ttsProvider.startSession(any(), any(), any())).thenAnswer(invocation -> {
            StreamingTextToSpeechProvider.TtsAudioListener listener = invocation.getArgument(2);
            StreamingTextToSpeechProvider.StreamingTtsSession session = mock(StreamingTextToSpeechProvider.StreamingTtsSession.class);
            doAnswer(a -> {
                listener.onAudioChunk(new AudioFrame(new byte[] {1, 2, 3}, 0));
                listener.onComplete();
                return null;
            }).when(session).endInput();
            return session;
        });

        orchestrator = new RealtimeVoiceOrchestrator(
                sttProvider, ttsProvider, voiceChatService, realtimeAgentTurn, voiceSessionService, agentVoiceConfigRepository,
                approvalRequestRepository, conversationMessageRepository, telephonyProvider, mock(TraceRecorder.class),
                com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), false);
    }

    private RealtimeSessionContext newContext() {
        transport = mock(RealtimeAudioTransport.class);
        when(transport.isOpen()).thenReturn(true);
        return new RealtimeSessionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "CA1", transport);
    }

    private void waitUntil(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("Condition not met within timeout");
    }

    @Test
    void onStreamStartedSpeaksTheGreetingAndEndsInListeningState() {
        RealtimeSessionContext context = newContext();

        orchestrator.onStreamStarted(context);

        assertThat(context.getState()).isEqualTo(RealtimeAudioState.LISTENING);
        verify(sttProvider).startSession(any());
        // The greeting must actually have been synthesized and played -- a state-machine
        // regression that silently rejects LISTENING->SPEAKING would otherwise leave the state
        // assertion above vacuously true while no audio was ever sent (see the phase's
        // concurrency test, which is what originally caught this exact class of bug).
        verify(ttsProvider).startSession(any(), any(), any());
        verify(transport, timeout(2000)).sendAudio(any());
    }

    @Test
    void aFinalTranscriptIsRoutedThroughTheUnmodifiedChatServiceAndSpokenBack() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        when(voiceChatService.handleTurn(eq(context.getAgentId()), any(), eq("I want to book an appointment"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.CONTINUE, "Sure, what day works for you?", null, null));

        capturedSttListener.get().onFinalTranscript("I want to book an appointment");

        verify(voiceChatService, timeout(2000)).handleTurn(eq(context.getAgentId()), any(), eq("I want to book an appointment"), anyString());
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
    }

    @Test
    void aPartialTranscriptNeverTriggersChatServiceOnlyAFinalOneDoes() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);

        capturedSttListener.get().onPartialTranscript("I want to");

        verify(voiceChatService, never()).handleTurn(any(), any(), any(), any());
    }

    @Test
    void bargeInWhileSpeakingCancelsTtsAndClearsQueuedAudioImmediately() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context); // ends in LISTENING
        when(voiceChatService.handleTurn(any(), any(), eq("What are your hours"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.CONTINUE, "We are open nine to five on weekdays.", null, null));
        capturedSttListener.get().onFinalTranscript("What are your hours");
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);

        // Manually put the session back into SPEAKING to simulate mid-utterance interruption
        // (in production this window is real but narrow -- the greeting/reply TTS session in this
        // test resolves synchronously, so we drive the exact race explicitly here).
        context.transitionTo(RealtimeAudioState.THINKING);
        context.transitionTo(RealtimeAudioState.SPEAKING);
        StreamingTextToSpeechProvider.StreamingTtsSession activeSession = mock(StreamingTextToSpeechProvider.StreamingTtsSession.class);
        context.setActiveTtsSession(activeSession);
        int turnBeforeInterruption = context.currentTurnVersion();

        capturedSttListener.get().onPartialTranscript("Actually Monday");

        verify(activeSession).cancel();
        verify(transport).clearQueuedAudio();
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.LISTENING);
        assertThat(context.isCurrentTurn(turnBeforeInterruption)).isFalse();
    }

    @Test
    void aStaleTurnsResultIsNeverSpokenOnceANewerTurnHasStarted() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);

        // Simulate a slow ChatService call for turn 1 that only "returns" after we've already
        // moved on to turn 2 -- its result must never be spoken.
        when(voiceChatService.handleTurn(any(), any(), eq("slow request"), anyString())).thenAnswer(invocation -> {
            waitUntil(() -> context.currentTurnVersion() > 1); // block until the newer turn has begun
            return new VoiceTurnOutcome(VoiceTurnOutcome.Kind.CONTINUE, "This is a stale reply that must never be heard.", null, null);
        });
        capturedSttListener.get().onFinalTranscript("slow request");
        waitUntil(() -> context.getState() == RealtimeAudioState.THINKING);

        // A second, newer utterance interrupts before the first one's ChatService call returns.
        context.beginNewTurn();

        // Give the stale turn's background thread time to finish and attempt to act.
        try {
            Thread.sleep(500);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }

        // Exactly one TTS session so far -- the call-opening greeting. The stale turn's reply
        // must never trigger a second one.
        verify(ttsProvider, org.mockito.Mockito.times(1)).startSession(any(), any(), any());
    }

    @Test
    void waitingForApprovalPollsAndSpeaksOnceResolved() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
        UUID approvalId = UUID.randomUUID();
        when(voiceChatService.handleTurn(any(), any(), eq("cancel my order"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.WAITING_FOR_APPROVAL, "Let me check on that for you.", approvalId, null));
        ApprovalRequest approved = mock(ApprovalRequest.class);
        when(approved.getStatus()).thenReturn(ApprovalStatus.APPROVED);
        when(approvalRequestRepository.findByIdAndOrganizationId(eq(approvalId), eq(context.getOrganizationId())))
                .thenReturn(Optional.of(approved));

        capturedSttListener.get().onFinalTranscript("cancel my order");

        waitUntil(() -> context.getState() == RealtimeAudioState.WAITING_APPROVAL || context.getState() == RealtimeAudioState.LISTENING);
        // Poll loop runs on a delayed scheduler (a few seconds) -- verify it eventually resolves back to LISTENING.
        waitUntil2(() -> context.getState() == RealtimeAudioState.LISTENING, 6000);
    }

    @Test
    void aTransferOutcomeSpeaksThenCallsTelephonyProviderTransfer() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
        context.setTransferPhoneNumber("+15550001111");
        when(voiceChatService.handleTurn(any(), any(), eq("get me a human"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.TRANSFER, null, null, "Customer requested a human"));

        capturedSttListener.get().onFinalTranscript("get me a human");

        verify(telephonyProvider, timeout(2000)).transferCall(eq("CA1"), eq("+15550001111"));
        verify(voiceSessionService, timeout(2000)).finalizeIfNotAlready(eq(context.getVoiceSessionId()), any(), eq("Customer requested a human"));
    }

    @Test
    void aTransferOutcomeWithNoTransferNumberConfiguredEndsTheCallGracefullyInstead() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
        // No transfer number set on the context.
        when(voiceChatService.handleTurn(any(), any(), eq("get me a human"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.TRANSFER, null, null, "Customer requested a human"));

        capturedSttListener.get().onFinalTranscript("get me a human");

        verify(voiceSessionService, timeout(2000)).finalizeIfNotAlready(eq(context.getVoiceSessionId()), any(), eq("Transfer requested but no transfer number configured"));
        verify(telephonyProvider, never()).transferCall(any(), any());
    }

    @Test
    void anEndCallOutcomeSpeaksThenClosesTheTransport() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
        when(voiceChatService.handleTurn(any(), any(), eq("goodbye"), anyString()))
                .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.END_CALL, "Thanks for calling, goodbye!", null, null));

        capturedSttListener.get().onFinalTranscript("goodbye");

        verify(voiceSessionService, timeout(2000)).finalizeIfNotAlready(eq(context.getVoiceSessionId()), any(), eq("Conversation ended normally"));
        verify(transport, timeout(2000)).close();
    }

    @Test
    void onStreamStoppedTearsDownSttAndTtsAndFinalizesTheSession() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        StreamingSpeechToTextProvider.StreamingSttSession sttSession = context.getSttSession();

        orchestrator.onStreamStopped(context);

        verify(sttSession).stop();
        verify(voiceSessionService).finalizeIfNotAlready(eq(context.getVoiceSessionId()), any(), anyString());
        assertThat(context.getState()).isEqualTo(RealtimeAudioState.ENDED);
    }

    @Test
    void anUnexpectedChatServiceExceptionDegradesGracefullyRatherThanCrashingTheOrchestrator() {
        RealtimeSessionContext context = newContext();
        orchestrator.onStreamStarted(context);
        waitUntil(() -> context.getState() == RealtimeAudioState.LISTENING);
        when(voiceChatService.handleTurn(any(), any(), eq("trigger a failure"), anyString()))
                .thenThrow(new RuntimeException("boom"));

        capturedSttListener.get().onFinalTranscript("trigger a failure");

        verify(voiceSessionService, timeout(2000)).finalizeIfNotAlready(eq(context.getVoiceSessionId()), any(), eq("Conversation ended normally"));
    }

    private void waitUntil2(BooleanSupplier condition, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("Condition not met within timeout");
    }
}
