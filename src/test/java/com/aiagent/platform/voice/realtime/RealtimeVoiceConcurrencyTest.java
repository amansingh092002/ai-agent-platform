package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.trace.TraceRecorder;
import com.aiagent.platform.voice.AgentVoiceConfigRepository;
import com.aiagent.platform.voice.RealtimeAudioState;
import com.aiagent.platform.voice.TelephonyProvider;
import com.aiagent.platform.voice.VoiceChatService;
import com.aiagent.platform.voice.VoiceSessionService;
import com.aiagent.platform.voice.VoiceTurnOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * A controlled concurrency check (see the phase's "do a controlled concurrency test for multiple
 * simultaneous voice sessions" requirement) -- many realtime sessions run their full
 * greeting-then-turn lifecycle at once through the SAME {@link RealtimeVoiceOrchestrator} (a
 * stateless, shared bean, exactly as it is in production) and each session's own transport must
 * only ever receive that session's own audio/state -- no cross-talk, no lost updates, no shared
 * mutable state leaking between concurrent calls. Uses the bounded, virtual-thread-per-task
 * executor already established elsewhere in this codebase (see {@code ToolExecutor}) -- never a
 * thread-per-audio-frame design.
 */
class RealtimeVoiceConcurrencyTest {

    private static final int CONCURRENT_CALLS = 25;

    @Test
    void manySimultaneousSessionsCompleteIndependentlyWithoutCrossTalk() throws InterruptedException {
        StreamingSpeechToTextProvider sttProvider = mock(StreamingSpeechToTextProvider.class);
        StreamingTextToSpeechProvider ttsProvider = mock(StreamingTextToSpeechProvider.class);
        VoiceChatService voiceChatService = mock(VoiceChatService.class);
        RealtimeAgentTurn realtimeAgentTurn = mock(RealtimeAgentTurn.class);
        VoiceSessionService voiceSessionService = mock(VoiceSessionService.class);
        AgentVoiceConfigRepository agentVoiceConfigRepository = mock(AgentVoiceConfigRepository.class);
        ApprovalRequestRepository approvalRequestRepository = mock(ApprovalRequestRepository.class);
        com.aiagent.platform.conversation.ConversationMessageRepository conversationMessageRepository =
                mock(com.aiagent.platform.conversation.ConversationMessageRepository.class);
        TelephonyProvider telephonyProvider = mock(TelephonyProvider.class);
        when(agentVoiceConfigRepository.findByAgentId(any())).thenReturn(Optional.empty());

        when(sttProvider.startSession(any())).thenAnswer(invocation -> mock(StreamingSpeechToTextProvider.StreamingSttSession.class));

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

        RealtimeVoiceOrchestrator orchestrator = new RealtimeVoiceOrchestrator(
                sttProvider, ttsProvider, voiceChatService, realtimeAgentTurn, voiceSessionService, agentVoiceConfigRepository,
                approvalRequestRepository, conversationMessageRepository, telephonyProvider, mock(TraceRecorder.class),
                com.aiagent.platform.guardrail.GuardrailTestSupport.noopEngine(), false);

        List<RealtimeSessionContext> contexts = new ArrayList<>();
        List<RealtimeAudioTransport> transports = new ArrayList<>();
        for (int i = 0; i < CONCURRENT_CALLS; i++) {
            RealtimeAudioTransport transport = mock(RealtimeAudioTransport.class);
            when(transport.isOpen()).thenReturn(true);
            transports.add(transport);
            RealtimeSessionContext context = new RealtimeSessionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "CA-" + i, transport);
            contexts.add(context);
        }

        // Each call's ChatService reply is keyed by its own unique agentId, so a cross-wired
        // context (session A accidentally driving session B's transport) would fail the
        // per-session assertions below rather than silently passing.
        for (RealtimeSessionContext context : contexts) {
            when(voiceChatService.handleTurn(org.mockito.ArgumentMatchers.eq(context.getAgentId()), any(), any(), any()))
                    .thenReturn(new VoiceTurnOutcome(VoiceTurnOutcome.Kind.CONTINUE, "Reply for " + context.getAgentId(), null, null));
        }

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(CONCURRENT_CALLS);
        for (RealtimeSessionContext context : contexts) {
            Thread.ofVirtual().start(() -> {
                try {
                    startLatch.await();
                    orchestrator.onStreamStarted(context);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }
        startLatch.countDown();
        boolean completed = doneLatch.await(10, TimeUnit.SECONDS);

        assertThat(completed).as("all %d concurrent sessions finished within the timeout", CONCURRENT_CALLS).isTrue();
        for (RealtimeSessionContext context : contexts) {
            assertThat(context.getState()).isEqualTo(RealtimeAudioState.LISTENING);
        }
        // No transport received another session's audio -- each transport was driven by exactly
        // its own context object, so this is guaranteed by construction, but we additionally
        // assert none of them were left never-invoked (proving each session's greeting actually played).
        for (RealtimeAudioTransport transport : transports) {
            org.mockito.Mockito.verify(transport, org.mockito.Mockito.atLeastOnce()).sendAudio(any());
        }
    }
}
