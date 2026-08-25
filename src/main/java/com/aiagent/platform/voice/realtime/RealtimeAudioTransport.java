package com.aiagent.platform.voice.realtime;

/**
 * Provider-neutral, per-connection audio transport -- the ONLY thing above this interface that
 * knows a phone call is happening over Twilio Media Streams specifically is {@code
 * RealtimeMediaStreamHandler} (the Twilio wire-protocol translation boundary, mirroring {@code
 * VoiceWebhookController}'s existing "thin, provider-specific, zero business logic" role).
 * {@link RealtimeVoiceOrchestrator} and everything it calls (STT/TTS providers, {@code
 * VoiceChatService}/{@code ChatService}/{@code AgentRuntime}) only ever see this interface and
 * {@link AudioFrame} -- never a Twilio-specific payload shape. A future non-Twilio realtime
 * provider would implement this same interface with zero change anywhere else, exactly like
 * {@code TelephonyProvider}'s existing role for the synchronous V1 flow.
 *
 * <p>Implementations must never throw from any method -- a transport-level failure (the caller
 * hung up mid-write, a closed socket) is surfaced only via {@link #isOpen()} going false, never an
 * exception propagating into orchestration logic.
 */
public interface RealtimeAudioTransport {

    /** Sends one chunk of synthesized speech audio to the caller. A no-op once {@link #isOpen()} is false. */
    void sendAudio(AudioFrame frame);

    /** Requests a provider-level notification once every audio frame sent before this call has finished playing -- used to know precisely when the agent has stopped speaking (see {@code RealtimeVoiceOrchestrator}'s turn-completion tracking). */
    void sendMark(String markName);

    /**
     * The core barge-in primitive: immediately discards every frame of this application's own
     * previously-sent audio that the provider has buffered but not yet played -- see {@code
     * RealtimeVoiceOrchestrator}'s interruption handling. Does NOT close the connection.
     */
    void clearQueuedAudio();

    /** Closes the underlying connection -- the call has ended (transfer, normal goodbye, max duration, error). */
    void close();

    boolean isOpen();
}
