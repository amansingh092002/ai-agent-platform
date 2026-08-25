package com.aiagent.platform.voice;

import com.aiagent.platform.approval.ApprovalRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Owns the full inbound/outbound telephony webhook lifecycle -- signature verification, business-
 * hours/quota checks, routing, and the request/response TwiML loop. {@link VoiceWebhookController}
 * itself contains no business logic at all, per the phase's own explicit "do not put business
 * logic directly into the voice webhook/controller code" principle (mirroring {@code
 * WhatsAppWebhookController}'s identical convention).
 *
 * <p><strong>Processing model:</strong> synchronous request/response TwiML, exactly like the
 * WhatsApp phase's synchronous webhook processing -- Twilio's own {@code <Gather input="speech">}
 * performs speech recognition and waits for the customer to finish speaking before ever calling
 * this application, so there is no separate real-time media stream to manage in V1 (see {@code
 * SpeechToTextProvider}'s Javadoc). This keeps natural turn-taking latency low without a custom
 * WebSocket audio pipeline.
 */
@Service
public class VoiceWebhookService {

    private static final Logger log = LoggerFactory.getLogger(VoiceWebhookService.class);
    private static final int MAX_SILENT_RETRIES = 2;
    private static final int MAX_APPROVAL_POLLS = 20;
    private static final int APPROVAL_POLL_PAUSE_SECONDS = 3;
    private static final String DEFAULT_GREETING = "Hello, thanks for calling. How can I help you today?";
    private static final String DEFAULT_FALLBACK_MESSAGE = "I'm sorry, I'm having trouble helping with that right now. Someone will follow up with you soon. Goodbye.";
    private static final String NO_SPEECH_PROMPT = "Sorry, I didn't catch that. Could you say that again?";

    private final String authToken;
    private final String webhookBaseUrl;
    private final TwilioSignatureValidator signatureValidator;
    private final VoiceChannelRouter voiceChannelRouter;
    private final VoiceSessionService voiceSessionService;
    private final VoiceChatService voiceChatService;
    private final VoicePlanUsageService voicePlanUsageService;
    private final AgentVoiceConfigRepository agentVoiceConfigRepository;
    private final OrganizationVoiceConnectionRepository connectionRepository;
    private final VoiceSessionRepository voiceSessionRepository;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final OutboundCallScheduleRepository outboundCallScheduleRepository;
    private final TelephonyProvider telephonyProvider;
    private final SpeechToTextProvider speechToTextProvider;
    private final RealtimeVoiceAvailability realtimeVoiceAvailability;

    public VoiceWebhookService(
            @Value("${TWILIO_AUTH_TOKEN:}") String authToken,
            @Value("${TWILIO_WEBHOOK_BASE_URL:}") String webhookBaseUrl,
            TwilioSignatureValidator signatureValidator,
            VoiceChannelRouter voiceChannelRouter,
            VoiceSessionService voiceSessionService,
            VoiceChatService voiceChatService,
            VoicePlanUsageService voicePlanUsageService,
            AgentVoiceConfigRepository agentVoiceConfigRepository,
            OrganizationVoiceConnectionRepository connectionRepository,
            VoiceSessionRepository voiceSessionRepository,
            ApprovalRequestRepository approvalRequestRepository,
            ConversationMessageRepository conversationMessageRepository,
            OutboundCallScheduleRepository outboundCallScheduleRepository,
            TelephonyProvider telephonyProvider,
            SpeechToTextProvider speechToTextProvider,
            RealtimeVoiceAvailability realtimeVoiceAvailability) {
        this.authToken = authToken;
        this.webhookBaseUrl = webhookBaseUrl;
        this.signatureValidator = signatureValidator;
        this.voiceChannelRouter = voiceChannelRouter;
        this.voiceSessionService = voiceSessionService;
        this.voiceChatService = voiceChatService;
        this.voicePlanUsageService = voicePlanUsageService;
        this.agentVoiceConfigRepository = agentVoiceConfigRepository;
        this.connectionRepository = connectionRepository;
        this.voiceSessionRepository = voiceSessionRepository;
        this.approvalRequestRepository = approvalRequestRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.outboundCallScheduleRepository = outboundCallScheduleRepository;
        this.telephonyProvider = telephonyProvider;
        this.speechToTextProvider = speechToTextProvider;
        this.realtimeVoiceAvailability = realtimeVoiceAvailability;
    }

    private String mediaStreamUrl() {
        String wsBase = webhookBaseUrl.replaceFirst("^https://", "wss://").replaceFirst("^http://", "ws://");
        return wsBase + com.aiagent.platform.voice.realtime.RealtimeVoiceWebSocketConfig.MEDIA_STREAM_PATH;
    }

    public void verifySignature(String requestPath, String queryString, Map<String, String> formParams, String signatureHeader) {
        String url = webhookBaseUrl + requestPath + (queryString == null || queryString.isBlank() ? "" : "?" + queryString);
        if (!signatureValidator.isValid(authToken, url, formParams, signatureHeader)) {
            throw new InvalidTelephonySignatureException("Voice webhook signature verification failed");
        }
    }

    public String handleIncomingCall(Map<String, String> params) {
        String callSid = params.get("CallSid");
        String from = params.get("From");
        String to = params.get("To");
        if (callSid == null || from == null || to == null) {
            return TwiMLBuilder.reject();
        }

        Optional<VoiceRoutingResult> routing = voiceChannelRouter.resolve(to);
        if (routing.isEmpty()) {
            return TwiMLBuilder.reject();
        }
        VoiceRoutingResult resolved = routing.get();
        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(resolved.agentId()).orElse(null);
        if (config == null || !config.isVoiceEnabled()) {
            return TwiMLBuilder.reject();
        }

        if (!isWithinBusinessHours(config)) {
            return handleAfterHours(config, resolved.connection());
        }
        if (!voicePlanUsageService.hasMinutesRemaining(resolved.organizationId())) {
            return TwiMLBuilder.sayAndHangup(fallbackMessage(config), config.getVoiceId(), config.getLanguage());
        }

        VoiceSession session = voiceSessionService.createInboundSession(
                resolved.organizationId(), resolved.agentId(), from, callSid, MDC.get(CorrelationIdFilter.MDC_KEY));
        Conversation conversation = voiceChatService.resolveOrCreateConversation(resolved.organizationId(), resolved.agentId(), from);
        voiceSessionService.setConversationId(session.getId(), conversation.getId());

        log.info("Voice inbound call started organizationId={} agentId={} voiceSessionId={}", resolved.organizationId(), resolved.agentId(), session.getId());
        if (realtimeVoiceAvailability.isAvailable()) {
            String streamToken = UUID.randomUUID().toString();
            voiceSessionService.setStreamToken(session.getId(), streamToken);
            return TwiMLBuilder.connectStream(mediaStreamUrl(), streamToken);
        }
        String greeting = config.getGreeting() != null && !config.getGreeting().isBlank() ? config.getGreeting() : DEFAULT_GREETING;
        return TwiMLBuilder.sayAndGather(greeting, gatherUrl(session.getId(), 0), config.getVoiceId(), config.getLanguage());
    }

    public String handleOutboundConnected(UUID scheduleId, Map<String, String> params) {
        String callSid = params.get("CallSid");
        Optional<VoiceSession> maybeSession = voiceSessionService.findByExternalCallId(callSid);
        if (maybeSession.isEmpty()) {
            return TwiMLBuilder.reject();
        }
        VoiceSession session = maybeSession.get();
        voiceSessionService.markConnected(session.getId());
        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(session.getAgentId()).orElse(null);
        if (config == null) {
            return TwiMLBuilder.sayAndHangup(DEFAULT_FALLBACK_MESSAGE, null, "en-US");
        }
        Conversation conversation = voiceChatService.resolveOrCreateConversation(session.getOrganizationId(), session.getAgentId(), session.getPhoneNumber());
        voiceSessionService.setConversationId(session.getId(), conversation.getId());

        if (realtimeVoiceAvailability.isAvailable()) {
            String streamToken = UUID.randomUUID().toString();
            voiceSessionService.setStreamToken(session.getId(), streamToken);
            return TwiMLBuilder.connectStream(mediaStreamUrl(), streamToken);
        }
        String greeting = config.getGreeting() != null && !config.getGreeting().isBlank() ? config.getGreeting() : DEFAULT_GREETING;
        return TwiMLBuilder.sayAndGather(greeting, gatherUrl(session.getId(), 0), config.getVoiceId(), config.getLanguage());
    }

    public String handleGather(UUID sessionId, int silentRetryCount, Map<String, String> params) {
        VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
        String callSid = params.get("CallSid");
        if (callSid == null || !callSid.equals(session.getExternalCallId())) {
            // A CallSid that does not match the session it claims to belong to is exactly what a
            // forged/replayed request would look like -- never trusted, regardless of signature
            // validity for THIS request (the signature only proves Twilio sent it, not that it's
            // for the session the caller claims).
            throw new VoiceSessionNotFoundException();
        }

        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(session.getAgentId()).orElse(null);
        String voiceId = config == null ? null : config.getVoiceId();
        String language = config == null ? "en-US" : config.getLanguage();

        if (exceedsMaxDuration(session, config)) {
            voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "Max call duration reached");
            return TwiMLBuilder.sayAndHangup(fallbackMessage(config), voiceId, language);
        }

        String transcript = speechToTextProvider.extractTranscript(params);
        if (transcript.isBlank()) {
            if (silentRetryCount >= MAX_SILENT_RETRIES) {
                voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "No speech detected");
                return TwiMLBuilder.sayAndHangup(fallbackMessage(config), voiceId, language);
            }
            return TwiMLBuilder.sayAndGather(NO_SPEECH_PROMPT, gatherUrl(session.getId(), silentRetryCount + 1), voiceId, language);
        }

        VoiceTurnOutcome outcome = voiceChatService.handleTurn(session.getAgentId(), session.getConversationId(), transcript, fallbackMessage(config));
        return respondToOutcome(session, outcome, voiceId, language);
    }

    public String handleApprovalWait(UUID sessionId, UUID approvalId, int pollCount) {
        VoiceSession session = voiceSessionRepository.findById(sessionId).orElseThrow(VoiceSessionNotFoundException::new);
        AgentVoiceConfig config = agentVoiceConfigRepository.findByAgentId(session.getAgentId()).orElse(null);
        String voiceId = config == null ? null : config.getVoiceId();
        String language = config == null ? "en-US" : config.getLanguage();

        Optional<ApprovalRequest> approval = approvalRequestRepository.findByIdAndOrganizationId(approvalId, session.getOrganizationId());
        boolean stillPending = approval.map(a -> a.getStatus() == ApprovalStatus.PENDING).orElse(false);

        if (stillPending) {
            if (pollCount >= MAX_APPROVAL_POLLS) {
                voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "Approval wait timed out");
                return TwiMLBuilder.sayAndHangup(fallbackMessage(config), voiceId, language);
            }
            return TwiMLBuilder.pauseAndRedirect(approvalWaitUrl(session.getId(), approvalId, pollCount + 1), APPROVAL_POLL_PAUSE_SECONDS);
        }

        String reply = conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(session.getConversationId()).stream()
                .filter(m -> m.getRole() == ConversationMessageRole.ASSISTANT)
                .reduce((first, second) -> second)
                .map(m -> m.getContent())
                .orElse(fallbackMessage(config));
        return TwiMLBuilder.sayAndGather(reply, gatherUrl(session.getId(), 0), voiceId, language);
    }

    public void handleStatusCallback(Map<String, String> params) {
        String callSid = params.get("CallSid");
        String callStatus = params.get("CallStatus");
        if (callSid == null) {
            return;
        }
        voiceSessionService.applyProviderStatus(callSid, callStatus, null);
        syncOutboundScheduleStatus(callSid, callStatus);
    }

    /** Best-effort mirror of the call's final Twilio status onto its {@link OutboundCallSchedule} row (if this call was outbound-triggered at all) -- never fails the webhook response if no matching schedule exists (e.g. a manual "Call Now" that was never scheduled). */
    private void syncOutboundScheduleStatus(String callSid, String callStatus) {
        Optional<VoiceSession> session = voiceSessionService.findByExternalCallId(callSid);
        if (session.isEmpty() || session.get().getDirection() != CallDirection.OUTBOUND || callStatus == null) {
            return;
        }
        outboundCallScheduleRepository.findByVoiceSessionId(session.get().getId()).ifPresent(schedule -> {
            OutboundCallScheduleStatus status = switch (callStatus.toLowerCase()) {
                case "completed" -> OutboundCallScheduleStatus.COMPLETED;
                case "no-answer" -> OutboundCallScheduleStatus.NO_ANSWER;
                case "busy", "failed", "canceled" -> schedule.getAttempts() >= schedule.getMaxAttempts()
                        ? OutboundCallScheduleStatus.FAILED : OutboundCallScheduleStatus.RETRY_PENDING;
                default -> null;
            };
            if (status != null) {
                schedule.setStatus(status);
                outboundCallScheduleRepository.save(schedule);
            }
        });
    }

    private String respondToOutcome(VoiceSession session, VoiceTurnOutcome outcome, String voiceId, String language) {
        return switch (outcome.kind()) {
            case CONTINUE -> TwiMLBuilder.sayAndGather(outcome.speechText(), gatherUrl(session.getId(), 0), voiceId, language);
            case WAITING_FOR_APPROVAL -> {
                voiceSessionService.markWaiting(session.getId());
                yield TwiMLBuilder.sayPauseAndRedirect(
                        outcome.speechText(), approvalStartUrl(session.getId(), outcome.approvalId()), APPROVAL_POLL_PAUSE_SECONDS, voiceId, language);
            }
            case END_CALL -> {
                voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "Conversation ended normally");
                yield TwiMLBuilder.sayAndHangup(outcome.speechText(), voiceId, language);
            }
            case TRANSFER -> {
                Optional<OrganizationVoiceConnection> connection = connectionRepository.findByOrganizationId(session.getOrganizationId());
                String transferNumber = connection.map(OrganizationVoiceConnection::getTransferPhoneNumber).orElse(null);
                if (transferNumber == null || transferNumber.isBlank()) {
                    voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "Transfer requested but no transfer number configured");
                    yield TwiMLBuilder.sayAndHangup(
                            "I'm sorry, I'm not able to transfer you right now, but I've noted your request and someone will follow up. Goodbye.",
                            voiceId, language);
                }
                voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.TRANSFERRED, outcome.transferReason());
                yield TwiMLBuilder.sayAndDial("One moment, I'm connecting you now.", transferNumber, voiceId, language);
            }
        };
    }

    /** Twilio's Gather action URL is re-fetched with a fresh {@code speech} gather every turn -- {@code sessionId} is the trusted identity; the sibling {@code CallSid} form parameter is cross-checked against it, never trusted alone (see {@code handleGather}). */
    private String gatherUrl(UUID sessionId, int silentRetryCount) {
        return "/api/public/voice/gather?sessionId=" + sessionId + "&silentRetryCount=" + silentRetryCount;
    }

    private String approvalStartUrl(UUID sessionId, UUID approvalId) {
        return approvalWaitUrl(sessionId, approvalId, 0);
    }

    private String approvalWaitUrl(UUID sessionId, UUID approvalId, int pollCount) {
        return "/api/public/voice/approval-wait?sessionId=" + sessionId + "&approvalId=" + approvalId + "&pollCount=" + pollCount;
    }

    private String fallbackMessage(AgentVoiceConfig config) {
        return config != null && config.getFallbackMessage() != null && !config.getFallbackMessage().isBlank()
                ? config.getFallbackMessage() : DEFAULT_FALLBACK_MESSAGE;
    }

    private boolean exceedsMaxDuration(VoiceSession session, AgentVoiceConfig config) {
        if (session.getStartedAt() == null) {
            return false;
        }
        int maxSeconds = config != null ? config.getMaxCallDurationSeconds() : 600;
        return java.time.temporal.ChronoUnit.SECONDS.between(session.getStartedAt(), LocalDateTime.now()) >= maxSeconds;
    }

    /** Business hours are optional (both bounds {@code null} means always available) and evaluated in the agent's own configured timezone -- never the server's. */
    private boolean isWithinBusinessHours(AgentVoiceConfig config) {
        if (config.getBusinessHoursStart() == null || config.getBusinessHoursEnd() == null) {
            return true;
        }
        try {
            ZoneId zone = ZoneId.of(config.getBusinessHoursTimezone());
            LocalTime now = ZonedDateTime.now(zone).toLocalTime();
            LocalTime start = LocalTime.parse(config.getBusinessHoursStart());
            LocalTime end = LocalTime.parse(config.getBusinessHoursEnd());
            if (start.isBefore(end)) {
                return !now.isBefore(start) && now.isBefore(end);
            }
            // Overnight window (e.g. 20:00-09:00).
            return !now.isBefore(start) || now.isBefore(end);
        } catch (java.time.DateTimeException ex) {
            log.warn("Invalid business-hours configuration for agentId={} -- treating as always available", config.getAgentId());
            return true;
        }
    }

    private String handleAfterHours(AgentVoiceConfig config, OrganizationVoiceConnection connection) {
        return switch (config.getAfterHoursBehavior()) {
            case VOICEMAIL_MESSAGE, END_CALL -> TwiMLBuilder.sayAndHangup(fallbackMessage(config), config.getVoiceId(), config.getLanguage());
            case TRANSFER -> connection.getTransferPhoneNumber() != null && !connection.getTransferPhoneNumber().isBlank()
                    ? TwiMLBuilder.sayAndDial(fallbackMessage(config), connection.getTransferPhoneNumber(), config.getVoiceId(), config.getLanguage())
                    : TwiMLBuilder.sayAndHangup(fallbackMessage(config), config.getVoiceId(), config.getLanguage());
        };
    }
}
