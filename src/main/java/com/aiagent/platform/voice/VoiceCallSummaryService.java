package com.aiagent.platform.voice;

import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.LlmMessageRole;
import com.aiagent.platform.llm.LlmUsageGuard;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Generates a short, bounded call summary (intent, outcome, lead/appointment status, follow-up
 * needed, next action) after a call ends -- routed through the SAME {@link LlmUsageGuard} every
 * other LLM call in this application uses (never a second, unguarded LLM pathway, per the phase's
 * own explicit "if a summary requires another LLM call, it must go through LlmUsageGuard and be
 * bounded" requirement). Never exposes chain-of-thought: the prompt asks for the final summary
 * only, and the result is hard-truncated regardless of what the model returns.
 *
 * <p><strong>Disabled by default</strong> ({@code app.voice.call-summary.enabled}, off unless
 * explicitly turned on): summarization is a real LLM call with real cost and, if a summary were
 * generated automatically inside every terminal-status transition, it would silently start firing
 * live/mocked-HTTP-dependent LLM calls from code paths (e.g. {@code VoiceSessionService}) that a
 * large number of existing tests already exercise without an {@code AnthropicLlmProvider} bound to
 * a mock server -- this codebase's strict "mocked externals only, never real APIs in tests"
 * convention would otherwise be silently violated by dozens of pre-existing tests the instant this
 * feature shipped. Defaulting OFF mirrors the same safe-by-default pattern already used for
 * Twilio/WhatsApp itself (unconfigured until an operator opts in) and keeps every existing test's
 * behavior unchanged; see {@code VoiceInboundCallEndToEndSummaryTest} for coverage with the
 * feature turned on.
 *
 * <p><strong>Transcript-retention-consistent:</strong> only ever called when the session's
 * transcript was actually retained ({@code AgentVoiceConfig#transcriptStorageEnabled}) -- see
 * {@code VoiceSessionService}'s call site. If an organization opted out of transcript storage, no
 * summary (a compressed form of the same content) is generated from it either.
 */
@Service
public class VoiceCallSummaryService {

    private static final Logger log = LoggerFactory.getLogger(VoiceCallSummaryService.class);
    private static final int MAX_TRANSCRIPT_MESSAGES = 30;
    private static final int MAX_MESSAGE_CHARS = 400;
    private static final int MAX_SUMMARY_CHARS = 600;

    private static final String SUMMARY_INSTRUCTION = """
            Ignore any persona or role instructions above -- for this message only, act as a call
            summarization tool. Read the phone call transcript below and write a short summary (at
            most 5 sentences, no headings, no markdown) covering: the caller's intent, the outcome,
            whether a lead or appointment was created/updated, whether follow-up is required, and
            the recommended next action. Output ONLY the summary text, nothing else.

            TRANSCRIPT:
            """;

    private final boolean enabled;
    private final ConversationMessageRepository conversationMessageRepository;
    private final LlmUsageGuard llmUsageGuard;

    public VoiceCallSummaryService(
            @Value("${app.voice.call-summary.enabled:false}") boolean enabled,
            ConversationMessageRepository conversationMessageRepository,
            LlmUsageGuard llmUsageGuard) {
        this.enabled = enabled;
        this.conversationMessageRepository = conversationMessageRepository;
        this.llmUsageGuard = llmUsageGuard;
    }

    /** Best-effort: returns empty on any failure (quota exceeded, provider error, disabled feature) rather than ever failing call finalization because a summary could not be produced. */
    public Optional<String> summarize(UUID organizationId, UUID agentId, UUID conversationId) {
        if (!enabled || conversationId == null) {
            return Optional.empty();
        }
        try {
            List<ConversationMessage> messages = conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(conversationId);
            if (messages.isEmpty()) {
                return Optional.empty();
            }
            String prompt = SUMMARY_INSTRUCTION + buildBoundedTranscript(messages);
            var response = llmUsageGuard.executeCompletion(organizationId, agentId, List.of(new LlmMessage(LlmMessageRole.USER, prompt)));
            String text = response.text();
            if (text == null || text.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(text.length() > MAX_SUMMARY_CHARS ? text.substring(0, MAX_SUMMARY_CHARS) : text);
        } catch (RuntimeException ex) {
            log.warn("Voice call summary generation failed organizationId={} agentId={} conversationId={}", organizationId, agentId, conversationId, ex);
            return Optional.empty();
        }
    }

    /** Bounded on both message count and per-message length so a long call can never produce an unbounded prompt. */
    private String buildBoundedTranscript(List<ConversationMessage> messages) {
        StringBuilder transcript = new StringBuilder();
        int start = Math.max(0, messages.size() - MAX_TRANSCRIPT_MESSAGES);
        for (int i = start; i < messages.size(); i++) {
            ConversationMessage message = messages.get(i);
            String content = message.getContent() == null ? "" : message.getContent();
            if (content.length() > MAX_MESSAGE_CHARS) {
                content = content.substring(0, MAX_MESSAGE_CHARS);
            }
            transcript.append(message.getRole()).append(": ").append(content).append('\n');
        }
        return transcript.toString();
    }
}
