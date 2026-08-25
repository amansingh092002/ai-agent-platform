package com.aiagent.platform.voice.realtime;

/**
 * Provider-neutral streaming text-to-speech -- text is fed in incrementally (ideally aligned to
 * sentence/phrase boundaries, see {@code SpokenTextChunker}) and audio comes back as it is
 * synthesized, rather than waiting for an entire response before speech starts (see the phase's
 * "do not wait for an entire long response before starting to speak" requirement).
 *
 * <p>{@link StreamingTtsSession#cancel()} is the synthesis half of barge-in: it stops the provider
 * from producing any further audio for the cancelled turn immediately. This is defense in depth,
 * not the sole guarantee -- {@code RealtimeVoiceOrchestrator} additionally checks {@code
 * RealtimeSessionContext#isCurrentTurn(int)} before forwarding any audio chunk that arrives after
 * cancellation was requested, since a chunk already in flight when {@link
 * StreamingTtsSession#cancel()} is called can still race in.
 */
public interface StreamingTextToSpeechProvider {

    boolean isConfigured();

    StreamingTtsSession startSession(String voiceId, String language, TtsAudioListener listener);

    interface StreamingTtsSession {

        /** Feeds the next chunk of text to synthesize -- callers should pass complete sentences/phrases where possible, never mid-word fragments. */
        void sendText(String textChunk);

        /** Signals no more text is coming for this turn -- the provider flushes and finalizes any remaining audio, then calls {@link TtsAudioListener#onComplete()}. */
        void endInput();

        /** Immediately stops synthesis and discards anything not yet delivered -- the barge-in primitive. Idempotent. */
        void cancel();
    }

    interface TtsAudioListener {

        void onAudioChunk(AudioFrame frame);

        void onComplete();

        void onError(Throwable error);
    }
}
