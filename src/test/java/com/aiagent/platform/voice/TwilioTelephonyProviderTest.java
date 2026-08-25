package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

/** {@link TwilioTelephonyProvider} must never throw -- mirrors {@code WhatsAppProviderTest}'s identical "provider never throws" verification. */
class TwilioTelephonyProviderTest {

    @Test
    void initiatingACallSucceeds() {
        TwilioApiClient apiClient = mock(TwilioApiClient.class);
        when(apiClient.initiateOutboundCall(anyString(), anyString(), anyString(), anyString())).thenReturn("CA123");
        TwilioTelephonyProvider provider = new TwilioTelephonyProvider(apiClient);

        TelephonyCallResult result = provider.initiateOutboundCall("+15551234567", "+15557654321", "https://app/answer", "https://app/status");

        assertThat(result.success()).isTrue();
        assertThat(result.externalCallId()).isEqualTo("CA123");
    }

    @Test
    void aClientFailureDuringInitiationBecomesASafeFailureResult() {
        TwilioApiClient apiClient = mock(TwilioApiClient.class);
        when(apiClient.initiateOutboundCall(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new VoiceIntegrationException(VoiceIntegrationException.Category.PROVIDER_UNAVAILABLE, "down"));
        TwilioTelephonyProvider provider = new TwilioTelephonyProvider(apiClient);

        TelephonyCallResult result = provider.initiateOutboundCall("+1", "+2", "url", "url");

        assertThat(result.success()).isFalse();
        assertThat(result.safeFailureReason()).isNotBlank();
    }

    @Test
    void endCallNeverThrowsEvenOnFailure() {
        TwilioApiClient apiClient = mock(TwilioApiClient.class);
        org.mockito.Mockito.doThrow(new VoiceIntegrationException(VoiceIntegrationException.Category.NOT_FOUND, "gone"))
                .when(apiClient).endCall(anyString());
        TwilioTelephonyProvider provider = new TwilioTelephonyProvider(apiClient);

        provider.endCall("CA123");
    }

    @Test
    void transferCallRedirectsWithDialTwiml() {
        TwilioApiClient apiClient = mock(TwilioApiClient.class);
        TwilioTelephonyProvider provider = new TwilioTelephonyProvider(apiClient);

        TelephonyCallResult result = provider.transferCall("CA123", "+15551234567");

        assertThat(result.success()).isTrue();
        verify(apiClient).redirectCall(org.mockito.ArgumentMatchers.eq("CA123"), org.mockito.ArgumentMatchers.contains("+15551234567"));
    }

    @Test
    void getCallStatusReturnsNullRatherThanThrowingOnFailure() {
        TwilioApiClient apiClient = mock(TwilioApiClient.class);
        when(apiClient.getCallStatus(anyString())).thenThrow(new VoiceIntegrationException(VoiceIntegrationException.Category.TIMEOUT, "timeout"));
        TwilioTelephonyProvider provider = new TwilioTelephonyProvider(apiClient);

        assertThat(provider.getCallStatus("CA123")).isNull();
    }
}
