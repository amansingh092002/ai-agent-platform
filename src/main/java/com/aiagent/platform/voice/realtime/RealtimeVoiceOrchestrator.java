package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.guardrail.GuardrailContext;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.PolicyDecision;
import com.aiagent.platform.guardrail.PolicyDecisionAction;
import com.aiagent.platform.trace.AgentTraceExecutionType;
import com.aiagent.platform.trace.AgentTraceStatus;
import com.aiagent.platform.trace.TraceRecorder;
import com.aiagent.platform.trace.TraceStepType;
import com.aiagent.platform.voice.AgentVoiceConfig;
import com.aiagent.platform.voice.AgentVoiceConfigRepository;
import com.aiagent.platform.voice.RealtimeAudioState;
import com.aiagent.platform.voice.SpokenTextChunker;
import com.aiagent.platform.voice.TelephonyProvider;
import com.aiagent.platform.voice.VoiceChatService;
import com.aiagent.platform.voice.VoiceSessionService;
import com.aiagent.platform.voice.VoiceSessionStatus;
import com.aiagent.platform.voice.VoiceTurnOutcome;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The real-time turn-taking brain: audio transport, speech lifecycle, interruption, and streaming
 * state -- see the phase's own architecture split, reproduced verbatim in this class's package
 * Javadoc note.
 *
 * <p><strong>Two reasoning paths (see {@link #llmStreamingEnabled}):</strong> when {@code
 * app.voice.realtime.llm-streaming-enabled} is on, a finalized utterance is run through {@link
 * RealtimeAgentTurn} (streaming LLM generation, tokens spoken as they arrive). Otherwise -- or the
 * instant {@link RealtimeAgentTurn} itself reports {@link RealtimeAgentTurnResult.Kind#FALLBACK_REQUIRED}
 * (no streaming provider registered for the agent, or its very first round failed before anything
 * was produced) -- this class falls back to the exact same unmodified {@link
 * VoiceChatService#handleTurn} (non-streaming reasoning, still over a live realtime audio
 * connection) that Voice Realtime V2 already used. Reasoning itself never lives in two places:
 * both paths ultimately execute tools/approval/memory/RAG through the SAME authoritative
 * components (see {@link RealtimeAgentTurn}'s own Javadoc).
 *
 * <p><strong>Barge-in:</strong> a caller's speech arriving while the agent is {@link
 * RealtimeAudioState#SPEAKING} (or still {@link RealtimeAudioState#THINKING}/generating)
 * immediately cancels the active TTS session AND the active LLM stream (if either is open), tells
 * the transport to discard any audio Twilio has buffered but not yet played, and bumps the
 * session's turn version (see {@link RealtimeSessionContext#beginNewTurn()}) -- invalidating
 * whatever turn produced that speech so its result can never resurface.
 */
@Component
public class RealtimeVoiceOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(RealtimeVoiceOrchestrator.class);
    private static final int MAX_APPROVAL_POLLS = 20;
    private static final int APPROVAL_POLL_INTERVAL_SECONDS = 3;
    private static final String DEFAULT_GREETING = "Hello, thanks for calling. How can I help you today?";
    private static final String DEFAULT_FALLBACK_MESSAGE = "I'm sorry, I'm having trouble helping with that right now. Someone will follow up with you soon. Goodbye.";
    private static final String APPROVAL_TIMEOUT_MESSAGE = "I'm sorry, this is taking longer than expected. Someone will follow up with you soon. Goodbye.";
    private static final String TRANSFER_UNAVAILABLE_MESSAGE = "I'm sorry, I'm not able to transfer you right now, but I've noted your request and someone will follow up. Goodbye.";
    private static final String TRANSFER_MESSAGE = "One moment, I'm connecting you now.";
    private static final String TOOL_FILLER_MESSAGE = "One moment.";

    private final StreamingSpeechToTextProvider sttProvider;
    private final StreamingTextToSpeechProvider ttsProvider;
    private final VoiceChatService voiceChatService;
    private final RealtimeAgentTurn realtimeAgentTurn;
    private final VoiceSessionService voiceSessionService;
    private final AgentVoiceConfigRepository agentVoiceConfigRepository;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final TelephonyProvider telephonyProvider;
    private final TraceRecorder traceRecorder;
    private final GuardrailEngine guardrailEngine;
    private final boolean llmStreamingEnabled;
    private final ExecutorService turnExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService approvalPollScheduler = Executors.newSingleThreadScheduledExecutor(
            runnable -> Thread.ofVirtual().name("realtime-voice-approval-poll").unstarted(runnable));

    public RealtimeVoiceOrchestrator(
            StreamingSpeechToTextProvider sttProvider,
            StreamingTextToSpeechProvider ttsProvider,
            VoiceChatService voiceChatService,
            RealtimeAgentTurn realtimeAgentTurn,
            VoiceSessionService voiceSessionService,
            AgentVoiceConfigRepository agentVoiceConfigRepository,
            ApprovalRequestRepository approvalRequestRepository,
            ConversationMessageRepository conversationMessageRepository,
            TelephonyProvider telephonyProvider,
            TraceRecorder traceRecorder,
            GuardrailEngine guardrailEngine,
            @Value("${app.voice.realtime.llm-streaming-enabled:false}") boolean llmStreamingEnabled) {
        this.sttProvider = sttProvider;
        this.ttsProvider = ttsProvider;
        this.voiceChatService = voiceChatService;
        this.realtimeAgentTurn = realtimeAgentTurn;
        this.voiceSessionService = voiceSessionService;
        this.agentVoiceConfigRepository = agentVoiceConfigRepository;
        this.approvalRequestRepository = approvalRequestRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.telephonyProvider = telephonyProvider;
        this.traceRecorder = traceRecorder;
        this.guardrailEngine = guardrailEngine;
        this.llmStreamingEnabled = llmStreamingEnabled;
    }

    /** The stream is open and Twilio has sent its {@code start} event -- begin listening and speak the greeting. */
    public void onStreamStarted(RealtimeSessionContext context) {
        context.transitionTo(RealtimeAudioState.LISTENING);
        voiceSessionService.updateRealtimeSnapshot(context.getVoiceSessionId(), RealtimeAudioState.LISTENING, context.currentTurnVersion());
        context.setSttSession(sttProvider.startSession(new SttListener(context)));

        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(context.getAgentId()).orElse(null);
        String greeting = config != null && config.getGreeting() != null && !config.getGreeting().isBlank() ? config.getGreeting() : DEFAULT_GREETING;
        int turnId = context.currentTurnVersion();
        speak(context, turnId, greeting, config, () -> context.transitionTo(RealtimeAudioState.LISTENING));
    }

    /** One inbound audio frame from the caller -- always forwarded to STT regardless of current state; barge-in is detected from the resulting transcript callbacks, not from the mere presence of audio (comfort noise/silence still produces frames). */
    public void onAudioFrame(RealtimeSessionContext context, AudioFrame frame) {
        StreamingSpeechToTextProvider.StreamingSttSession session = context.getSttSession();
        if (session != null) {
            session.sendAudioChunk(frame);
        }
    }

    /** The call/stream ended -- tears down any in-flight synthesis/recognition and finalizes the underlying {@code VoiceSession} exactly like V1 does for a Gather/Say call. */
    public void onStreamStopped(RealtimeSessionContext context) {
        cancelActiveTts(context);
        cancelActiveLlmStream(context);
        StreamingSpeechToTextProvider.StreamingSttSession sttSession = context.getSttSession();
        if (sttSession != null) {
            sttSession.stop();
        }
        context.transitionTo(RealtimeAudioState.ENDING);
        context.transitionTo(RealtimeAudioState.ENDED);
        voiceSessionService.updateRealtimeSnapshot(context.getVoiceSessionId(), RealtimeAudioState.ENDED, context.currentTurnVersion());
        voiceSessionService.finalizeIfNotAlready(context.getVoiceSessionId(), VoiceSessionStatus.COMPLETED, "Realtime stream closed");
    }

    private void handlePartialTranscript(RealtimeSessionContext context, String partial) {
        if (partial == null || partial.isBlank()) {
            return;
        }
        RealtimeAudioState state = context.getState();
        if (state == RealtimeAudioState.SPEAKING) {
            log.info("Realtime voice barge-in detected voiceSessionId={}", context.getVoiceSessionId());
            cancelActiveTts(context);
            cancelActiveLlmStream(context);
            context.getTransport().clearQueuedAudio();
            context.transitionTo(RealtimeAudioState.INTERRUPTED);
            context.beginNewTurn();
            context.transitionTo(RealtimeAudioState.LISTENING);
        } else if (state == RealtimeAudioState.THINKING) {
            // The agent hasn't started speaking yet -- nothing audible to cancel, but an
            // in-flight streaming LLM round (if any) is stopped immediately rather than left to
            // run to completion for nothing, and the in-flight non-streaming ChatService call's
            // eventual result must still be discarded once the caller's new utterance finalizes.
            cancelActiveLlmStream(context);
            context.beginNewTurn();
        }
    }

    private void handleFinalTranscript(RealtimeSessionContext context, String transcript) {
        if (transcript == null || transcript.isBlank() || context.isTerminal()) {
            return;
        }
        int turnId = context.beginNewTurn();
        if (!context.transitionTo(RealtimeAudioState.THINKING)) {
            return; // e.g. already ending/ended -- safely dropped
        }
        voiceSessionService.updateRealtimeSnapshot(context.getVoiceSessionId(), RealtimeAudioState.THINKING, turnId);
        turnExecutor.submit(() -> processTurn(context, turnId, transcript));
    }

    private void processTurn(RealtimeSessionContext context, int turnId, String transcript) {
        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(context.getAgentId()).orElse(null);
        String fallback = fallbackMessage(config);

        if (llmStreamingEnabled) {
            RealtimeAgentTurnResult streamed = runStreamingTurn(context, turnId, transcript, config);
            if (!context.isCurrentTurn(turnId)) {
                return; // a newer turn started while streaming was in flight -- already handled/discarded
            }
            if (streamed.kind() != RealtimeAgentTurnResult.Kind.FALLBACK_REQUIRED) {
                dispatchStreamingResult(context, turnId, streamed, config, fallback);
                return;
            }
            log.info("Realtime streaming LLM unavailable for this turn -- falling back to non-streaming reasoning voiceSessionId={}", context.getVoiceSessionId());
        }

        VoiceTurnOutcome outcome;
        try {
            outcome = voiceChatService.handleTurn(context.getAgentId(), context.getConversationId(), transcript, fallback);
        } catch (RuntimeException ex) {
            log.error("Realtime voice turn failed voiceSessionId={}", context.getVoiceSessionId(), ex);
            outcome = new VoiceTurnOutcome(VoiceTurnOutcome.Kind.END_CALL, fallback, null, null);
        }
        if (!context.isCurrentTurn(turnId)) {
            return; // a newer turn has since started (barge-in or a subsequent utterance) -- discard silently
        }

        VoiceTurnOutcome finalOutcome = outcome;
        switch (finalOutcome.kind()) {
            case CONTINUE -> speak(context, turnId, finalOutcome.speechText(), config, () -> context.transitionTo(RealtimeAudioState.LISTENING));
            case WAITING_FOR_APPROVAL -> {
                context.transitionTo(RealtimeAudioState.WAITING_APPROVAL);
                speak(context, turnId, finalOutcome.speechText(), config, () -> pollApproval(context, turnId, finalOutcome.approvalId(), 0));
            }
            case END_CALL -> speak(context, turnId, finalOutcome.speechText(), config, () -> endCall(context, "Conversation ended normally"));
            case TRANSFER -> handleTransfer(context, turnId, finalOutcome);
        }
    }

    /**
     * Runs {@link RealtimeAgentTurn} with a lazily-opened, long-lived TTS session spanning the
     * whole (possibly multi-round) turn -- text is spoken incrementally as it streams in, rather
     * than waiting for the turn to fully finish (see {@link LiveTtsSession}). Never throws: a
     * generation-loop exception is degraded to a safe fallback result, matching {@code
     * processTurn}'s non-streaming try/catch.
     */
    private RealtimeAgentTurnResult runStreamingTurn(RealtimeSessionContext context, int turnId, String transcript, AgentVoiceConfig config) {
        String voiceId = config == null ? null : config.getVoiceId();
        String language = config == null ? "en-US" : config.getLanguage();
        LiveTtsSession liveTts = new LiveTtsSession(context, turnId, voiceId, language);

        RealtimeAgentTurnListener listener = new RealtimeAgentTurnListener() {
            @Override
            public void onSpeechChunk(String chunk) {
                liveTts.speak(chunk);
            }

            @Override
            public void onToolExecuting(String toolName) {
                if (!liveTts.hasSpokenAnything()) {
                    liveTts.speak(TOOL_FILLER_MESSAGE);
                }
            }
        };

        // Phase L: one trace per streaming turn, same shared AgentTrace model as every other
        // channel (see AgentTrace's Javadoc) -- turn-level granularity only (a single REQUEST +
        // FINAL_RESPONSE/ERROR step), not the per-round LLM/tool step detail ChatService records,
        // since RealtimeAgentTurn's internal multi-round streaming state machine is not (yet)
        // wired to produce TraceStepRecords -- a deliberate, documented scope trim; see the phase
        // final report. Never throws: startTrace/recordStep/finalizeTrace are all best-effort.
        UUID traceId = traceRecorder.startTrace(
                context.getOrganizationId(), context.getAgentId(), context.getConversationId(), ConversationChannel.VOICE,
                AgentTraceExecutionType.VOICE_TURN, null);
        traceRecorder.recordStep(traceId, TraceStepType.REQUEST, "voice_transcript", true, 0, transcript, null, null);

        // Phase M: checked BEFORE realtimeAgentTurn.run -- see GuardrailEngine#evaluateInput's
        // Javadoc. A BLOCK_AND_RESPOND is spoken via the SAME LiveTtsSession the streaming turn
        // itself would have used, then the call continues normally (LISTENING); an ESCALATE skips
        // straight to the EXISTING transfer flow (never a second handoff implementation) -- see
        // handleTransfer, reached via RealtimeAgentTurnResult.transfer(...) exactly as if the
        // model itself had called transfer_to_human.
        PolicyDecision inputDecision = guardrailEngine.evaluateInput(
                GuardrailContext.forInput(context.getOrganizationId(), context.getAgentId(), ConversationChannel.VOICE, context.getConversationId(), false, transcript));
        RealtimeAgentTurnResult result;
        if (inputDecision.action() == PolicyDecisionAction.ESCALATE) {
            traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, inputDecision.reasonCode(), false, 0, transcript, "escalated", null);
            result = RealtimeAgentTurnResult.transfer(inputDecision.reasonCode());
        } else if (inputDecision.action() == PolicyDecisionAction.BLOCK_AND_RESPOND) {
            traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, inputDecision.reasonCode(), false, 0, transcript, inputDecision.safeMessage(), null);
            liveTts.speak(inputDecision.safeMessage());
            result = RealtimeAgentTurnResult.completed(inputDecision.safeMessage());
        } else {
            if (inputDecision.flagged()) {
                traceRecorder.recordStep(traceId, TraceStepType.GUARDRAIL, inputDecision.reasonCode(), true, 0, transcript, "flagged", null);
            }
            try {
                result = realtimeAgentTurn.run(context, turnId, transcript, listener);
            } catch (RuntimeException ex) {
                log.error("Realtime streaming agent turn failed voiceSessionId={}", context.getVoiceSessionId(), ex);
                result = RealtimeAgentTurnResult.failed(fallbackMessage(config));
            }
        }
        finalizeVoiceTrace(traceId, result);
        // Blocks THIS turn's own dedicated thread (never anything shared) until the last chunk of
        // audio has actually finished playing -- so dispatchStreamingResult's "what happens next"
        // (transition to LISTENING, start polling for approval, hang up) never races ahead of the
        // caller still hearing the tail of the reply. Bounded (never indefinite) since a barge-in
        // cancellation is not always guaranteed to itself fire a completion callback.
        liveTts.endTurnAndAwaitCompletion();
        return result;
    }

    private void finalizeVoiceTrace(UUID traceId, RealtimeAgentTurnResult result) {
        switch (result.kind()) {
            case COMPLETED -> {
                traceRecorder.recordStep(traceId, TraceStepType.FINAL_RESPONSE, "assistant_speech", true, 0, null, result.finalText(), null);
                traceRecorder.finalizeTrace(traceId, AgentTraceStatus.COMPLETED, null, null);
            }
            case APPROVAL_REQUIRED -> traceRecorder.finalizeTrace(traceId, AgentTraceStatus.APPROVAL_PAUSED, null, null);
            case TRANSFER -> traceRecorder.finalizeTrace(traceId, AgentTraceStatus.COMPLETED, null, null);
            case ABORTED_STALE -> traceRecorder.finalizeTrace(traceId, AgentTraceStatus.CANCELED, null, "Interrupted by caller (barge-in)");
            case FALLBACK_REQUIRED -> traceRecorder.finalizeTrace(traceId, AgentTraceStatus.FAILED, "FALLBACK_REQUIRED", "No streaming provider available; falling back to non-streaming voice.");
            case FAILED -> traceRecorder.finalizeTrace(traceId, AgentTraceStatus.FAILED, "TURN_FAILED", result.finalText());
        }
    }

    private void dispatchStreamingResult(RealtimeSessionContext context, int turnId, RealtimeAgentTurnResult result, AgentVoiceConfig config, String fallback) {
        switch (result.kind()) {
            case COMPLETED -> context.transitionTo(RealtimeAudioState.LISTENING);
            case APPROVAL_REQUIRED -> {
                context.transitionTo(RealtimeAudioState.WAITING_APPROVAL);
                pollApproval(context, turnId, result.approvalId(), 0);
            }
            case TRANSFER -> handleTransfer(context, turnId, new VoiceTurnOutcome(VoiceTurnOutcome.Kind.TRANSFER, null, null, result.transferReason()));
            case FAILED -> speak(context, turnId, result.finalText() != null ? result.finalText() : fallback, config, () -> endCall(context, "Conversation ended normally"));
            case ABORTED_STALE -> { } // already superseded -- nothing further to do
            case FALLBACK_REQUIRED -> throw new IllegalStateException("FALLBACK_REQUIRED must be handled by the caller before dispatch");
        }
    }

    private void handleTransfer(RealtimeSessionContext context, int turnId, VoiceTurnOutcome outcome) {
        String transferNumber = context.getTransferPhoneNumber();
        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(context.getAgentId()).orElse(null);
        if (transferNumber == null || transferNumber.isBlank()) {
            speak(context, turnId, TRANSFER_UNAVAILABLE_MESSAGE, config,
                    () -> endCall(context, "Transfer requested but no transfer number configured"));
            return;
        }
        speak(context, turnId, TRANSFER_MESSAGE, config, () -> {
            if (!context.isCurrentTurn(turnId)) {
                return;
            }
            voiceSessionService.finalizeIfNotAlready(context.getVoiceSessionId(), VoiceSessionStatus.TRANSFERRED, outcome.transferReason());
            telephonyProvider.transferCall(context.getExternalCallId(), transferNumber);
            context.getTransport().close();
        });
    }

    /**
     * Polls {@link ApprovalRequestRepository} on a bounded schedule while the call is still live
     * -- once resolved, speaks the REAL resumed final answer (the latest {@code ASSISTANT}
     * message, already persisted by {@code ApprovalService#approve}/{@code reject} via the
     * existing, unmodified {@code AgentRuntime#resume} path by the time this observes a terminal
     * status), exactly mirroring V1's {@code VoiceWebhookService#handleApprovalWait} -- never a
     * second approval mechanism, and never a generic "your request has been approved" placeholder.
     */
    private void pollApproval(RealtimeSessionContext context, int turnId, UUID approvalId, int pollCount) {
        if (!context.isCurrentTurn(turnId)) {
            return;
        }
        Optional<ApprovalRequest> approval = approvalRequestRepository.findByIdAndOrganizationId(approvalId, context.getOrganizationId());
        boolean stillPending = approval.map(a -> a.getStatus() == ApprovalStatus.PENDING).orElse(false);
        if (!stillPending) {
            AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(context.getAgentId()).orElse(null);
            String reply = conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(context.getConversationId()).stream()
                    .filter(m -> m.getRole() == ConversationMessageRole.ASSISTANT)
                    .reduce((first, second) -> second)
                    .map(m -> m.getContent())
                    .orElse(fallbackMessage(config));
            speak(context, turnId, reply, config, () -> context.transitionTo(RealtimeAudioState.LISTENING));
            return;
        }
        if (pollCount >= MAX_APPROVAL_POLLS) {
            AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(context.getAgentId()).orElse(null);
            speak(context, turnId, APPROVAL_TIMEOUT_MESSAGE, config, () -> endCall(context, "Approval wait timed out"));
            return;
        }
        approvalPollScheduler.schedule(
                () -> pollApproval(context, turnId, approvalId, pollCount + 1), APPROVAL_POLL_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void endCall(RealtimeSessionContext context, String outcome) {
        voiceSessionService.finalizeIfNotAlready(context.getVoiceSessionId(), VoiceSessionStatus.COMPLETED, outcome);
        context.getTransport().close();
    }

    /** Speaks a COMPLETE, already-known {@code text} via streaming TTS, chunked at natural sentence boundaries -- see {@link SpokenTextChunker}. Used for the greeting and every non-streaming-LLM outcome (fallback path, transfer messages, approval resolution). Every chunk send re-checks {@link RealtimeSessionContext#isCurrentTurn(int)} so a barge-in mid-utterance stops feeding further text immediately. */
    private void speak(RealtimeSessionContext context, int turnId, String text, AgentVoiceConfig config, Runnable onComplete) {
        if (!context.isCurrentTurn(turnId) || context.isTerminal()) {
            return;
        }
        if (!context.transitionTo(RealtimeAudioState.SPEAKING)) {
            return;
        }
        voiceSessionService.updateRealtimeSnapshot(context.getVoiceSessionId(), RealtimeAudioState.SPEAKING, turnId);
        String voiceId = config == null ? null : config.getVoiceId();
        String language = config == null ? "en-US" : config.getLanguage();
        List<String> chunks = SpokenTextChunker.chunk(text);
        if (chunks.isEmpty()) {
            onComplete.run();
            return;
        }

        StreamingTextToSpeechProvider.StreamingTtsSession session = ttsProvider.startSession(
                voiceId, language, new TtsListener(context, turnId, onComplete));
        context.setActiveTtsSession(session);
        for (String chunk : chunks) {
            if (!context.isCurrentTurn(turnId)) {
                session.cancel();
                return;
            }
            session.sendText(chunk);
        }
        session.endInput();
    }

    private void cancelActiveTts(RealtimeSessionContext context) {
        StreamingTextToSpeechProvider.StreamingTtsSession session = context.getActiveTtsSession();
        if (session != null) {
            session.cancel();
        }
    }

    private void cancelActiveLlmStream(RealtimeSessionContext context) {
        var handle = context.getActiveLlmStream();
        if (handle != null) {
            handle.cancel();
        }
    }

    private String fallbackMessage(AgentVoiceConfig config) {
        return config != null && config.getFallbackMessage() != null && !config.getFallbackMessage().isBlank()
                ? config.getFallbackMessage() : DEFAULT_FALLBACK_MESSAGE;
    }

    /**
     * A single TTS session spanning an ENTIRE (possibly multi-round, tool-call-interrupted)
     * streaming turn -- opened lazily on the first chunk of text (at which point the session
     * transitions to {@link RealtimeAudioState#SPEAKING}) and kept open across tool executions,
     * rather than reconnecting per round; {@link #endTurn()} signals no more text is coming once
     * {@code RealtimeAgentTurn#run} has returned, deferring "what happens next" until the
     * provider confirms the last audio chunk has actually finished (see {@link #onFinalAction}).
     */
    private final class LiveTtsSession {
        private static final long COMPLETION_TIMEOUT_SECONDS = 5;

        private final RealtimeSessionContext context;
        private final int turnId;
        private final String voiceId;
        private final String language;
        private final java.util.concurrent.CountDownLatch completionLatch = new java.util.concurrent.CountDownLatch(1);
        private volatile StreamingTextToSpeechProvider.StreamingTtsSession session;
        private volatile boolean anySpoken = false;
        private long sequence = 0;

        private LiveTtsSession(RealtimeSessionContext context, int turnId, String voiceId, String language) {
            this.context = context;
            this.turnId = turnId;
            this.voiceId = voiceId;
            this.language = language;
        }

        synchronized void speak(String chunk) {
            if (chunk == null || chunk.isBlank() || !context.isCurrentTurn(turnId)) {
                return;
            }
            if (session == null) {
                if (!context.transitionTo(RealtimeAudioState.SPEAKING)) {
                    return;
                }
                voiceSessionService.updateRealtimeSnapshot(context.getVoiceSessionId(), RealtimeAudioState.SPEAKING, turnId);
                session = ttsProvider.startSession(voiceId, language, new LiveTtsListener());
                context.setActiveTtsSession(session);
            }
            anySpoken = true;
            session.sendText(chunk);
        }

        boolean hasSpokenAnything() {
            return anySpoken;
        }

        /**
         * Call once the turn's own reasoning has fully returned -- flushes the TTS session (if
         * one was ever opened) and BLOCKS this turn's own dedicated thread until the provider
         * confirms the last audio chunk has actually finished (or {@link
         * #COMPLETION_TIMEOUT_SECONDS} elapses -- a barge-in cancellation is not always
         * guaranteed to itself fire a completion callback, and this must never hang forever).
         */
        void endTurnAndAwaitCompletion() {
            boolean hadSession;
            synchronized (this) {
                hadSession = session != null;
                if (hadSession) {
                    session.endInput();
                }
            }
            if (!hadSession) {
                return;
            }
            try {
                if (!completionLatch.await(COMPLETION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    log.warn("Realtime voice streaming TTS did not confirm completion within {}s voiceSessionId={}", COMPLETION_TIMEOUT_SECONDS, context.getVoiceSessionId());
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        private final class LiveTtsListener implements StreamingTextToSpeechProvider.TtsAudioListener {
            @Override
            public void onAudioChunk(AudioFrame frame) {
                if (!context.isCurrentTurn(turnId)) {
                    return;
                }
                context.getTransport().sendAudio(new AudioFrame(frame.pcmuBytes(), sequence++));
            }

            @Override
            public void onComplete() {
                completionLatch.countDown();
            }

            @Override
            public void onError(Throwable error) {
                log.warn("Realtime voice streaming TTS error voiceSessionId={}", context.getVoiceSessionId(), error);
                completionLatch.countDown();
            }
        }
    }

    private final class SttListener implements StreamingSpeechToTextProvider.SttListener {
        private final RealtimeSessionContext context;

        private SttListener(RealtimeSessionContext context) {
            this.context = context;
        }

        @Override
        public void onPartialTranscript(String transcript) {
            handlePartialTranscript(context, transcript);
        }

        @Override
        public void onFinalTranscript(String transcript) {
            handleFinalTranscript(context, transcript);
        }

        @Override
        public void onError(Throwable error) {
            log.warn("Realtime voice STT error voiceSessionId={}", context.getVoiceSessionId(), error);
        }
    }

    private final class TtsListener implements StreamingTextToSpeechProvider.TtsAudioListener {
        private final RealtimeSessionContext context;
        private final int turnId;
        private final Runnable onComplete;
        private long sequence = 0;

        private TtsListener(RealtimeSessionContext context, int turnId, Runnable onComplete) {
            this.context = context;
            this.turnId = turnId;
            this.onComplete = onComplete;
        }

        @Override
        public void onAudioChunk(AudioFrame frame) {
            if (!context.isCurrentTurn(turnId)) {
                return; // stale -- a barge-in cancelled this turn after this chunk was already in flight
            }
            context.getTransport().sendAudio(new AudioFrame(frame.pcmuBytes(), sequence++));
        }

        @Override
        public void onComplete() {
            if (context.isCurrentTurn(turnId)) {
                onComplete.run();
            }
        }

        @Override
        public void onError(Throwable error) {
            log.warn("Realtime voice TTS error voiceSessionId={}", context.getVoiceSessionId(), error);
            if (context.isCurrentTurn(turnId)) {
                context.transitionTo(RealtimeAudioState.LISTENING);
            }
        }
    }
}
