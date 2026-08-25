package com.aiagent.platform.voice;

/**
 * Provider-neutral text-to-speech abstraction -- {@code AgentRuntime} never depends on this or
 * knows it exists; only {@code VoiceChatService} calls it to prepare the model's reply for
 * spoken output before it is embedded in TwiML.
 *
 * <p><strong>V1 implementation choice (see the phase's own "choose one practical provider
 * combination that works reliably with the selected telephony provider" requirement):</strong>
 * actual speech synthesis is performed by Twilio's own {@code <Say>} TwiML verb -- the simplest,
 * most production-viable pairing with the chosen telephony provider, requiring no separate
 * vendor integration, API key, or audio-format negotiation. {@link TwilioBuiltInSpeechProvider}
 * therefore does not call a real TTS API itself; it prepares text (stripping markdown/formatting
 * unsuitable for spoken output -- see {@link SpeechFormatter}) for Twilio to actually speak. This
 * interface exists so a future real-time streaming provider (Deepgram, ElevenLabs, ...) can be
 * substituted without changing {@code VoiceChatService} or {@code VoiceWebhookController}.
 */
public interface TextToSpeechProvider {

    /** Returns text safe to embed in a TwiML {@code <Say>} element -- never markdown, never excessively long. */
    String prepareForSpeech(String text);
}
