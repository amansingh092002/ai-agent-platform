package com.aiagent.platform.voice.realtime;

/**
 * Provider-neutral streaming speech-to-text -- the realtime counterpart of V1's {@code
 * SpeechToTextProvider} (which simply reads Twilio's own already-transcribed {@code
 * SpeechResult} webhook parameter). Here, THIS application streams raw audio to the provider and
 * receives partial and final transcripts back as they happen, rather than waiting for an entire
 * utterance before recognition starts -- see the phase's "the system should NOT wait for the
 * entire call turn before starting speech recognition" requirement.
 *
 * <p><strong>Partial vs. final:</strong> a partial transcript is speculative and MAY change on a
 * later callback for the same utterance -- it may be used for turn-detection/observability, but
 * must never trigger a tool call or any other side-effecting action (see the phase's explicit
 * "only stable/finalized utterances may trigger business actions" requirement). Only a final
 * transcript is ever handed to {@code RealtimeVoiceOrchestrator}'s turn-processing path.
 */
public interface StreamingSpeechToTextProvider {

    boolean isConfigured();

    /** Opens one streaming recognition session for the lifetime of a call -- never throws; a connection failure is reported via {@link SttListener#onError} instead. */
    StreamingSttSession startSession(SttListener listener);

    interface StreamingSttSession {

        void sendAudioChunk(AudioFrame frame);

        /** Ends the session (call finished/transferred/failed) -- idempotent, safe to call more than once. */
        void stop();
    }

    interface SttListener {

        void onPartialTranscript(String transcript);

        void onFinalTranscript(String transcript);

        void onError(Throwable error);
    }
}
