package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.instagram.InstagramChatService;
import com.aiagent.platform.voice.OutboundCallPurpose;
import com.aiagent.platform.voice.OutboundCallService;
import com.aiagent.platform.whatsapp.WhatsAppChatService;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The channel-neutral action abstraction section 20 asks for -- {@link JourneyExecutionRunner}
 * never talks to WhatsApp/Instagram/Voice directly, only to this class, and this class never
 * contains any channel-specific AI logic itself; it only delegates to the exact same systems
 * every other channel already uses.
 *
 * <p><strong>{@code SEND_MESSAGE} reuses {@link WhatsAppChatService#handleInboundMessage}/{@link
 * InstagramChatService#handleInboundMessage} verbatim</strong> -- despite the "inbound"-sounding
 * name, that method already does exactly what a proactive follow-up needs: resolve-or-create the
 * customer's stable conversation, run it through the real {@code ChatService}/{@code
 * AgentRuntime} (memory, RAG, tools, guardrails, approval all apply automatically), and dispatch
 * the result back over the channel -- see the phase's own explicit "the LLM crafts the actual
 * wording, the journey engine never becomes a second AI brain" architecture principle. The
 * {@code purposePrompt} passed as {@code text} is a journey-author-written instruction (e.g.
 * "Follow up on their interest in a 2BHK apartment"), never anything from untrusted input.
 *
 * <p><strong>{@code MAKE_CALL} never talks to Twilio</strong> -- it only creates an {@code
 * OutboundCallSchedule} row via {@link OutboundCallService#scheduleSystemTriggered}, and the
 * EXISTING {@code OutboundCallScheduler}/{@code OutboundCallPolicyService} pipeline (do-not-call,
 * quiet hours, concurrent/hourly/daily limits, monthly minute quota) takes it from there,
 * unmodified -- see the phase's own explicit "never directly call Twilio from the journey engine"
 * requirement.
 *
 * <p><strong>Phase Q1.1 -- {@code dryRun} (journey evaluation safety):</strong> {@code true} only
 * when {@link JourneyExecutionRunner#process(UUID, boolean)} is driving an evaluation case (see
 * {@code EvaluationRunner}'s journey-case path), never during a real scheduler tick. {@code
 * executeSendMessage} threads it into {@code WhatsAppChatService}/{@code InstagramChatService}'s
 * own dry-run overload (skips the real outbound push, still runs the real {@code ChatService}/
 * {@code AgentRuntime} turn with tools simulated). {@code executeMakeCall} in dry-run mode never
 * calls {@link OutboundCallService#scheduleSystemTriggered} AT ALL -- not even to write a
 * scheduled-but-flagged row -- because a real {@code OutboundCallSchedule} row would eventually be
 * picked up and dialed for real by the existing, completely unmodified {@code
 * OutboundCallScheduler}; skipping the call entirely is the only way to guarantee that can never
 * happen, mirroring the same "return a clearly-labeled simulated success instead of performing the
 * real action" convention {@code ToolExecutionContext#dryRun()}'s tools already use.
 */
@Component
public class JourneyActionExecutor {

    private static final Logger log = LoggerFactory.getLogger(JourneyActionExecutor.class);

    private final WhatsAppChatService whatsAppChatService;
    private final InstagramChatService instagramChatService;
    private final OutboundCallService outboundCallService;

    public JourneyActionExecutor(
            WhatsAppChatService whatsAppChatService, InstagramChatService instagramChatService, OutboundCallService outboundCallService) {
        this.whatsAppChatService = whatsAppChatService;
        this.instagramChatService = instagramChatService;
        this.outboundCallService = outboundCallService;
    }

    public JourneyActionOutcome executeSendMessage(
            UUID organizationId, UUID agentId, ConversationChannel channel, String externalIdentity, String purposePrompt, boolean dryRun) {
        try {
            switch (channel) {
                case WHATSAPP -> whatsAppChatService.handleInboundMessage(organizationId, agentId, externalIdentity, purposePrompt, dryRun);
                case INSTAGRAM -> instagramChatService.handleInboundMessage(organizationId, agentId, externalIdentity, purposePrompt, dryRun);
                default -> throw new IllegalArgumentException("SEND_MESSAGE is not supported for channel " + channel);
            }
            return JourneyActionOutcome.SUCCESS;
        } catch (RuntimeException ex) {
            log.warn("Journey SEND_MESSAGE action failed organizationId={} channel={}", organizationId, channel, ex);
            return JourneyActionOutcome.FAILED;
        }
    }

    public JourneyActionOutcome executeMakeCall(UUID organizationId, UUID agentId, String phoneNumber, UUID relatedLeadId, boolean dryRun) {
        if (dryRun) {
            log.info("Dry-run MAKE_CALL simulated (no OutboundCallSchedule row written, no real call will ever be placed) organizationId={}", organizationId);
            return JourneyActionOutcome.SUCCESS;
        }
        try {
            outboundCallService.scheduleSystemTriggered(
                    organizationId, agentId, phoneNumber, null, OutboundCallPurpose.FOLLOW_UP, LocalDateTime.now(), "UTC", relatedLeadId, null);
            return JourneyActionOutcome.SUCCESS;
        } catch (RuntimeException ex) {
            log.warn("Journey MAKE_CALL action failed organizationId={}", organizationId, ex);
            return JourneyActionOutcome.FAILED;
        }
    }
}
