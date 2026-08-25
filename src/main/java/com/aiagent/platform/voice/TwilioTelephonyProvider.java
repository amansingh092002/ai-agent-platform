package com.aiagent.platform.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The only {@link TelephonyProvider} implementation in this phase. Never throws -- see the
 * interface Javadoc -- every {@link TwilioApiClient} failure is caught here and turned into a
 * safe {@link TelephonyCallResult#failure(String)}, mirroring {@code MetaWhatsAppProvider}'s
 * identical "provider never throws" boundary.
 */
@Component
public class TwilioTelephonyProvider implements TelephonyProvider {

    private static final Logger log = LoggerFactory.getLogger(TwilioTelephonyProvider.class);

    private final TwilioApiClient apiClient;

    public TwilioTelephonyProvider(TwilioApiClient apiClient) {
        this.apiClient = apiClient;
    }

    @Override
    public boolean isConfigured() {
        return apiClient.isConfigured();
    }

    @Override
    public TelephonyCallResult initiateOutboundCall(String toPhone, String fromPhone, String answerWebhookUrl, String statusCallbackUrl) {
        try {
            String callSid = apiClient.initiateOutboundCall(toPhone, fromPhone, answerWebhookUrl, statusCallbackUrl);
            log.info("Voice outbound call initiated fromPhoneLength={} toPhoneLength={}", fromPhone.length(), toPhone.length());
            return TelephonyCallResult.success(callSid);
        } catch (RuntimeException ex) {
            log.warn("Voice outbound call initiation failed", ex);
            return TelephonyCallResult.failure("Could not place the outbound call");
        }
    }

    @Override
    public void endCall(String externalCallId) {
        try {
            apiClient.endCall(externalCallId);
        } catch (RuntimeException ex) {
            log.warn("Ending voice call failed externalCallId={}", externalCallId, ex);
        }
    }

    @Override
    public TelephonyCallResult transferCall(String externalCallId, String transferToPhone) {
        try {
            apiClient.redirectCall(externalCallId, TwiMLBuilder.dial(transferToPhone));
            return TelephonyCallResult.success(externalCallId);
        } catch (RuntimeException ex) {
            log.warn("Voice call transfer failed externalCallId={}", externalCallId, ex);
            return TelephonyCallResult.failure("Could not transfer this call");
        }
    }

    @Override
    public String getCallStatus(String externalCallId) {
        try {
            return apiClient.getCallStatus(externalCallId);
        } catch (RuntimeException ex) {
            log.warn("Fetching voice call status failed externalCallId={}", externalCallId, ex);
            return null;
        }
    }
}
