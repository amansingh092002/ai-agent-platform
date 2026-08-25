package com.aiagent.platform.voice.realtime;

/**
 * One chunk of raw audio, in this application's own internal representation -- never a
 * Twilio-specific payload shape. {@link RealtimeAudioTransport} implementations translate to/from
 * whatever wire format their provider actually uses (see {@code TwilioMediaStreamTransport}'s
 * Javadoc for the codec this phase standardizes on); {@code AgentRuntime} and every tool remain
 * completely unaware any of this exists, exactly like {@code TelephonyProvider}'s existing
 * "provider-neutral, nothing leaks upward" contract.
 *
 * @param pcmuBytes 8kHz, 8-bit mu-law (G.711 PCMU) encoded audio -- see {@link
 *     RealtimeAudioTransport}'s Javadoc for why this phase standardizes on the telephony network's
 *     own native codec rather than transcoding to linear PCM at the transport boundary.
 * @param sequenceNumber monotonically increasing per stream direction -- lets a receiver detect
 *     dropped/reordered frames without depending on any provider-specific sequencing field.
 */
public record AudioFrame(byte[] pcmuBytes, long sequenceNumber) {
}
