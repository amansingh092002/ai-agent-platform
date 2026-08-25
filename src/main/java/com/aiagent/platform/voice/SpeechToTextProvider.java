package com.aiagent.platform.voice;

/**
 * Provider-neutral speech-to-text abstraction. In V1, actual speech recognition is performed
 * entirely by Twilio's own {@code <Gather input="speech">} TwiML verb -- Twilio posts the
 * already-transcribed text back to this application as the {@code SpeechResult} form parameter;
 * there is no raw audio for this application to process itself. {@link
 * TwilioBuiltInSpeechProvider#extractTranscript} is this interface's real implementation: it
 * reads that trusted, provider-supplied parameter rather than performing recognition itself. This
 * abstraction exists so a future real-time streaming STT provider can be substituted (e.g. via
 * Twilio Media Streams) without changing {@code VoiceChatService} or {@code
 * VoiceWebhookController} -- see {@link TextToSpeechProvider}'s Javadoc for the identical
 * reasoning on the TTS side.
 */
public interface SpeechToTextProvider {

    /** Extracts the transcribed customer utterance from the webhook's own form parameters -- never re-derives it from anything else. */
    String extractTranscript(java.util.Map<String, String> webhookFormParams);
}
