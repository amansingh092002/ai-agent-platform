package com.aiagent.platform.voice;

import com.aiagent.platform.llm.StreamingLlmProvider;
import com.aiagent.platform.voice.realtime.StreamingSpeechToTextProvider;
import com.aiagent.platform.voice.realtime.StreamingTextToSpeechProvider;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The single source of truth for "is Real-Time Voice actually usable right now," at both tiers:
 *
 * <ul>
 *   <li>{@link #isAvailable()} -- Real-Time Voice V2 (streaming audio): {@code
 *       app.voice.realtime.enabled} AND Twilio AND streaming STT AND streaming TTS must all be
 *       configured, exactly the same check {@code VoiceWebhookService} uses to decide whether to
 *       return {@code <Connect><Stream>} or fall back to V1's {@code <Gather>}.
 *   <li>{@link #isLlmStreamingAvailable()} -- Real-Time Voice V3 (streaming LLM generation on
 *       top): additionally requires {@code app.voice.realtime.llm-streaming-enabled} AND at least
 *       one {@link StreamingLlmProvider} to be registered at all (there is currently exactly one,
 *       Anthropic -- see that interface's Javadoc). Per-call/per-agent fallback (no provider
 *       registered for THAT agent's configured LLM provider) is handled separately by {@code
 *       RealtimeAgentTurn} itself; this flag only reflects the platform-wide capability.
 * </ul>
 *
 * Extracted here (rather than duplicated) so the dashboard ({@link VoiceConnectionService}) can
 * show the SAME answer the webhook/orchestrator layers actually act on, never a second,
 * possibly-drifted copy of the same logic.
 */
@Component
public class RealtimeVoiceAvailability {

    private final boolean realtimeEnabled;
    private final boolean llmStreamingEnabled;
    private final TelephonyProvider telephonyProvider;
    private final StreamingSpeechToTextProvider sttProvider;
    private final StreamingTextToSpeechProvider ttsProvider;
    private final List<StreamingLlmProvider> streamingLlmProviders;

    public RealtimeVoiceAvailability(
            @Value("${app.voice.realtime.enabled:false}") boolean realtimeEnabled,
            @Value("${app.voice.realtime.llm-streaming-enabled:false}") boolean llmStreamingEnabled,
            TelephonyProvider telephonyProvider,
            StreamingSpeechToTextProvider sttProvider,
            StreamingTextToSpeechProvider ttsProvider,
            List<StreamingLlmProvider> streamingLlmProviders) {
        this.realtimeEnabled = realtimeEnabled;
        this.llmStreamingEnabled = llmStreamingEnabled;
        this.telephonyProvider = telephonyProvider;
        this.sttProvider = sttProvider;
        this.ttsProvider = ttsProvider;
        this.streamingLlmProviders = streamingLlmProviders;
    }

    public boolean isAvailable() {
        return realtimeEnabled && telephonyProvider.isConfigured() && sttProvider.isConfigured() && ttsProvider.isConfigured();
    }

    public boolean isLlmStreamingAvailable() {
        return isAvailable() && llmStreamingEnabled && !streamingLlmProviders.isEmpty();
    }
}
