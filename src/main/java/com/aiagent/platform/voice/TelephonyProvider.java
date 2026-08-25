package com.aiagent.platform.voice;

/**
 * Provider-neutral telephony abstraction -- {@code AgentRuntime} and every tool remain entirely
 * unaware this interface (or Twilio) exists at all; only {@code OutboundCallService}/{@code
 * VoiceSessionService}/{@code VoiceWebhookController} depend on it. A future non-Twilio provider
 * (Vonage, ...) would implement this same interface with zero change anywhere else (mirrors
 * {@code WhatsAppProvider}'s identical role).
 *
 * <p>Implementations must never throw -- every outcome (including a failure to reach the
 * provider) is returned as a {@link TelephonyCallResult}, matching {@code WhatsAppProvider}'s
 * "never throws" rule. Inbound calls have no {@code createInboundCallSession} push method here --
 * an inbound call is announced by the provider calling {@code VoiceWebhookController} directly;
 * there is nothing for this application to initiate.
 */
public interface TelephonyProvider {

    boolean isConfigured();

    /** {@code answerWebhookUrl} is the TwiML endpoint the provider fetches once the call is answered; {@code statusCallbackUrl} receives lifecycle events (ringing/answered/completed/...). */
    TelephonyCallResult initiateOutboundCall(String toPhone, String fromPhone, String answerWebhookUrl, String statusCallbackUrl);

    void endCall(String externalCallId);

    /** Redirects a LIVE call to a human -- {@code transferToPhone} must already be a trusted, server-resolved number (see {@code OrganizationVoiceConnection#getTransferPhoneNumber()}), never anything from spoken content. */
    TelephonyCallResult transferCall(String externalCallId, String transferToPhone);

    String getCallStatus(String externalCallId);
}
