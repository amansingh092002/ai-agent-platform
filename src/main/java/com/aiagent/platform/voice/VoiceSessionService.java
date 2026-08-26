package com.aiagent.platform.voice;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Owns {@link VoiceSession} lifecycle -- creation, status transitions from telephony webhooks,
 * and finalization (duration/usage accounting, transcript retention). Every public method uses an
 * explicit {@link TransactionTemplate}, never {@code @Transactional}, since several of these are
 * called from within the same class (self-invocation, which an AOP-proxy-based annotation would
 * silently miss -- see {@code WhatsAppWebhookService#firstDelivery}'s identical, previously-found
 * bug and fix in the WhatsApp phase).
 */
@Service
public class VoiceSessionService {

    private static final Logger log = LoggerFactory.getLogger(VoiceSessionService.class);

    /** Twilio's own {@code CallStatus} vocabulary, mapped down to this application's smaller {@link VoiceSessionStatus} set (see that enum's "do not over-model provider-specific states" Javadoc). */
    private static final List<VoiceSessionStatus> TERMINAL_STATUSES = List.of(
            VoiceSessionStatus.COMPLETED, VoiceSessionStatus.FAILED, VoiceSessionStatus.NO_ANSWER,
            VoiceSessionStatus.BUSY, VoiceSessionStatus.CANCELED, VoiceSessionStatus.TRANSFERRED);

    private final VoiceSessionRepository voiceSessionRepository;
    private final VoiceUsageRecordRepository voiceUsageRecordRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final AgentVoiceConfigRepository agentVoiceConfigRepository;
    private final VoiceCallSummaryService voiceCallSummaryService;
    private final OutcomeEventService outcomeEventService;
    private final TransactionTemplate transactionTemplate;

    public VoiceSessionService(
            VoiceSessionRepository voiceSessionRepository,
            VoiceUsageRecordRepository voiceUsageRecordRepository,
            ConversationMessageRepository conversationMessageRepository,
            AgentVoiceConfigRepository agentVoiceConfigRepository,
            VoiceCallSummaryService voiceCallSummaryService,
            OutcomeEventService outcomeEventService,
            PlatformTransactionManager transactionManager) {
        this.voiceSessionRepository = voiceSessionRepository;
        this.voiceUsageRecordRepository = voiceUsageRecordRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.agentVoiceConfigRepository = agentVoiceConfigRepository;
        this.voiceCallSummaryService = voiceCallSummaryService;
        this.outcomeEventService = outcomeEventService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public VoiceSession createInboundSession(UUID organizationId, UUID agentId, String phoneNumber, String externalCallId, String requestId) {
        return transactionTemplate.execute(status -> {
            VoiceSession session = new VoiceSession();
            session.setOrganizationId(organizationId);
            session.setAgentId(agentId);
            session.setProvider(VoiceProviderType.TWILIO);
            session.setExternalCallId(externalCallId);
            session.setDirection(CallDirection.INBOUND);
            session.setPhoneNumber(phoneNumber);
            session.setStatus(VoiceSessionStatus.CONNECTED);
            session.setStartedAt(LocalDateTime.now());
            session.setAnsweredAt(LocalDateTime.now());
            session.setRequestId(requestId);
            session.setTranscriptStored(resolveTranscriptStorageEnabled(agentId));
            return voiceSessionRepository.save(session);
        });
    }

    public VoiceSession createOutboundSession(UUID organizationId, UUID agentId, String phoneNumber, String externalCallId, String requestId) {
        return transactionTemplate.execute(status -> {
            VoiceSession session = new VoiceSession();
            session.setOrganizationId(organizationId);
            session.setAgentId(agentId);
            session.setProvider(VoiceProviderType.TWILIO);
            session.setExternalCallId(externalCallId);
            session.setDirection(CallDirection.OUTBOUND);
            session.setPhoneNumber(phoneNumber);
            session.setStatus(VoiceSessionStatus.RINGING);
            session.setRequestId(requestId);
            session.setTranscriptStored(resolveTranscriptStorageEnabled(agentId));
            return voiceSessionRepository.save(session);
        });
    }

    public Optional<VoiceSession> findByExternalCallId(String externalCallId) {
        return transactionTemplate.execute(status -> voiceSessionRepository.findByExternalCallId(externalCallId));
    }

    public void markConnected(UUID sessionId) {
        transactionTemplate.executeWithoutResult(status -> {
            VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
            if (session.getStatus() == VoiceSessionStatus.RINGING) {
                session.setStatus(VoiceSessionStatus.CONNECTED);
                session.setAnsweredAt(LocalDateTime.now());
                if (session.getStartedAt() == null) {
                    session.setStartedAt(LocalDateTime.now());
                }
                voiceSessionRepository.save(session);
            }
        });
    }

    /** Real-Time Voice V2 -- a coarse, occasionally-called snapshot write of {@code RealtimeSessionContext}'s in-memory state, for observability/recovery only; never the authoritative source of truth (see {@link RealtimeAudioState}'s Javadoc). Safely ignores an already-ended session rather than throwing, since this can race harmlessly with call teardown. */
    public void updateRealtimeSnapshot(UUID sessionId, RealtimeAudioState state, int turnVersion) {
        transactionTemplate.executeWithoutResult(status -> voiceSessionRepository.findById(sessionId).ifPresent(session -> {
            session.setRealtimeStatus(state);
            session.setCurrentTurnVersion(turnVersion);
            session.setLastActivityAt(LocalDateTime.now());
            voiceSessionRepository.save(session);
        }));
    }

    /** Real-Time Voice V2 -- mints and persists the stream token / media-stream-sid identity a realtime call's {@code <Connect><Stream>} TwiML and {@code RealtimeMediaStreamHandler} both need (see that handler's Javadoc for why this is the trusted identity check). */
    public void setStreamToken(UUID sessionId, String streamToken) {
        transactionTemplate.executeWithoutResult(status -> voiceSessionRepository.findById(sessionId).ifPresent(session -> {
            session.setStreamToken(streamToken);
            voiceSessionRepository.save(session);
        }));
    }

    public void setMediaStreamSid(UUID sessionId, String mediaStreamSid) {
        transactionTemplate.executeWithoutResult(status -> voiceSessionRepository.findById(sessionId).ifPresent(session -> {
            session.setMediaStreamSid(mediaStreamSid);
            voiceSessionRepository.save(session);
        }));
    }

    public void markWaiting(UUID sessionId) {
        transactionTemplate.executeWithoutResult(status -> {
            VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
            session.setStatus(VoiceSessionStatus.WAITING);
            voiceSessionRepository.save(session);
        });
    }

    public void setConversationId(UUID sessionId, UUID conversationId) {
        transactionTemplate.executeWithoutResult(status -> {
            VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
            if (session.getConversationId() == null) {
                session.setConversationId(conversationId);
                session.setStatus(VoiceSessionStatus.IN_PROGRESS);
                voiceSessionRepository.save(session);
            }
        });
    }

    /** Maps a Twilio {@code CallStatus} status-callback value into this application's status vocabulary and, on a terminal status, finalizes the session (duration, usage record, transcript retention). Never throws on an unrecognized session -- a forged/unknown {@code CallSid} is simply logged and ignored, never treated as "must be a bug" (see {@code VoiceWebhookController}'s security Javadoc). */
    public void applyProviderStatus(String externalCallId, String twilioCallStatus, String outcome) {
        UUID finalizedSessionId = transactionTemplate.execute(status -> {
            Optional<VoiceSession> maybeSession = voiceSessionRepository.findByExternalCallId(externalCallId);
            if (maybeSession.isEmpty()) {
                log.warn("Voice status callback for an unknown call -- ignored");
                return null;
            }
            VoiceSession session = maybeSession.get();
            VoiceSessionStatus mapped = mapTwilioStatus(twilioCallStatus);
            session.setStatus(mapped);
            if (outcome != null) {
                session.setOutcome(outcome);
            }
            boolean shouldFinalize = TERMINAL_STATUSES.contains(mapped) && session.getEndedAt() == null;
            if (shouldFinalize) {
                finalize(session);
            }
            voiceSessionRepository.save(session);
            return shouldFinalize ? session.getId() : null;
        });
        if (finalizedSessionId != null) {
            generateSummaryBestEffort(finalizedSessionId);
        }
    }

    /** Called directly by {@code VoiceWebhookController} when the conversation loop itself decides to end the call (max duration, quota exhausted, normal goodbye) -- never waits for Twilio's own status callback to record duration/usage, so a session is never left un-finalized if that callback is ever missed. */
    public void finalizeIfNotAlready(UUID sessionId, VoiceSessionStatus finalStatus, String outcome) {
        boolean didFinalize = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
            if (session.getEndedAt() != null) {
                return false;
            }
            session.setStatus(finalStatus);
            if (outcome != null) {
                session.setOutcome(outcome);
            }
            finalize(session);
            voiceSessionRepository.save(session);
            return true;
        }));
        if (didFinalize) {
            generateSummaryBestEffort(sessionId);
        }
    }

    /**
     * Runs the (potentially slow, network-bound) LLM summary call OUTSIDE any open transaction --
     * mirroring {@code LlmUsageGuard}'s own "never hold a transaction across a provider call"
     * convention -- then persists the result, if any, in its own short transaction. {@link
     * VoiceCallSummaryService} itself no-ops (empty result, no LLM call at all) unless {@code
     * app.voice.call-summary.enabled} is turned on and the call's transcript was retained, so this
     * is a true no-op in every existing test/default-configuration deployment.
     */
    private void generateSummaryBestEffort(UUID sessionId) {
        VoiceSession session = voiceSessionRepository.findById(sessionId).orElse(null);
        if (session == null || !session.isTranscriptStored() || session.getConversationId() == null) {
            return;
        }
        voiceCallSummaryService.summarize(session.getOrganizationId(), session.getAgentId(), session.getConversationId())
                .ifPresent(summary -> transactionTemplate.executeWithoutResult(status ->
                        voiceSessionRepository.findById(sessionId).ifPresent(fresh -> {
                            fresh.setSummary(summary);
                            voiceSessionRepository.save(fresh);
                        })));
    }

    private void finalize(VoiceSession session) {
        session.setEndedAt(LocalDateTime.now());
        LocalDateTime start = session.getStartedAt() != null ? session.getStartedAt() : session.getEndedAt();
        int durationSeconds = (int) ChronoUnit.SECONDS.between(start, session.getEndedAt());
        session.setDurationSeconds(Math.max(durationSeconds, 0));

        VoiceUsageRecord usage = new VoiceUsageRecord();
        usage.setOrganizationId(session.getOrganizationId());
        usage.setAgentId(session.getAgentId());
        usage.setVoiceSessionId(session.getId());
        usage.setDirection(session.getDirection());
        usage.setDurationSeconds(session.getDurationSeconds());
        usage.setProvider(session.getProvider());
        usage.setStatus(session.getStatus());
        voiceUsageRecordRepository.save(usage);

        if (session.getStatus() == VoiceSessionStatus.COMPLETED) {
            outcomeEventService.record(
                    session.getOrganizationId(), session.getAgentId(), session.getConversationId(), ConversationChannel.VOICE,
                    OutcomeType.CALL_COMPLETED, OutcomeStatus.SUCCESS, OutcomeSourceType.VOICE_SESSION, session.getId(), null);
        }

        if (!session.isTranscriptStored() && session.getConversationId() != null) {
            conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(session.getConversationId())
                    .forEach(conversationMessageRepository::delete);
        }
    }

    private boolean resolveTranscriptStorageEnabled(UUID agentId) {
        return agentVoiceConfigRepository.findByAgentId(agentId).map(AgentVoiceConfig::isTranscriptStorageEnabled).orElse(true);
    }

    private VoiceSessionStatus mapTwilioStatus(String twilioCallStatus) {
        if (twilioCallStatus == null) {
            return VoiceSessionStatus.FAILED;
        }
        return switch (twilioCallStatus.toLowerCase()) {
            case "queued", "initiated" -> VoiceSessionStatus.RINGING;
            case "ringing" -> VoiceSessionStatus.RINGING;
            case "in-progress", "answered" -> VoiceSessionStatus.IN_PROGRESS;
            case "completed" -> VoiceSessionStatus.COMPLETED;
            case "busy" -> VoiceSessionStatus.BUSY;
            case "no-answer" -> VoiceSessionStatus.NO_ANSWER;
            case "canceled" -> VoiceSessionStatus.CANCELED;
            case "failed" -> VoiceSessionStatus.FAILED;
            default -> VoiceSessionStatus.FAILED;
        };
    }
}
