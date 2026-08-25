package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Covers the phase's explicit outbound-calling safeguard checklist: do-not-call, duplicate in-flight, rate limits, quiet hours. */
class OutboundCallPolicyServiceTest {

    private OutboundCallPolicyService service(
            DoNotCallEntryRepository doNotCallEntryRepository, VoiceSessionRepository voiceSessionRepository) {
        return new OutboundCallPolicyService(doNotCallEntryRepository, voiceSessionRepository, 20, 200, 5, "20:00", "09:00");
    }

    @Test
    void aNumberOnTheDoNotCallListIsRejected() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        when(doNotCallEntryRepository.existsByOrganizationIdAndPhoneNumber(any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service(doNotCallEntryRepository, voiceSessionRepository).requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC"))
                .isInstanceOf(DoNotCallException.class);
    }

    @Test
    void aNumberAlreadyInFlightIsRejectedAsADuplicateCall() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        when(voiceSessionRepository.findByOrganizationIdAndPhoneNumberAndStatusIn(any(), any(), anyList()))
                .thenReturn(List.of(new VoiceSession()));

        assertThatThrownBy(() -> service(doNotCallEntryRepository, voiceSessionRepository).requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC"))
                .isInstanceOf(OutboundCallPolicyViolationException.class)
                .hasMessageContaining("already in progress");
    }

    @Test
    void exceedingTheHourlyLimitIsRejected() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        when(voiceSessionRepository.countByOrganizationIdAndDirectionAndCreatedAtAfter(any(), eq(CallDirection.OUTBOUND), any()))
                .thenReturn(20L);

        assertThatThrownBy(() -> service(doNotCallEntryRepository, voiceSessionRepository).requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC"))
                .isInstanceOf(OutboundCallPolicyViolationException.class)
                .hasMessageContaining("hourly");
    }

    @Test
    void exceedingTheConcurrentCallLimitIsRejected() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        when(voiceSessionRepository.countByOrganizationIdAndDirectionAndStatusIn(any(), eq(CallDirection.OUTBOUND), anyList())).thenReturn(5L);

        assertThatThrownBy(() -> service(doNotCallEntryRepository, voiceSessionRepository).requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC"))
                .isInstanceOf(OutboundCallPolicyViolationException.class)
                .hasMessageContaining("concurrent");
    }

    @Test
    void aQuietHoursWindowCoveringTheEntireDayAlwaysRejects() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        OutboundCallPolicyService policy = new OutboundCallPolicyService(doNotCallEntryRepository, voiceSessionRepository, 20, 200, 5, "00:00", "23:59");

        assertThatThrownBy(() -> policy.requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC"))
                .isInstanceOf(OutboundCallPolicyViolationException.class)
                .hasMessageContaining("quiet hours");
    }

    @Test
    void anUnparseableTimezoneFallsBackToUtcRatherThanThrowingARawParsingException() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        OutboundCallPolicyService policy = new OutboundCallPolicyService(doNotCallEntryRepository, voiceSessionRepository, 20, 200, 5, "00:00", "00:01");

        // A bad timezone string must never surface as an unhandled java.time.DateTimeException --
        // it safely falls back to UTC and the call is otherwise allowed (this window is only one
        // minute wide, so it is "not quiet hours" almost always).
        assertThatCode(() -> policy.requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "not-a-real-timezone")).doesNotThrowAnyException();
    }

    @Test
    void aCallOutsideEveryLimitDuringAllowedHoursSucceeds() {
        DoNotCallEntryRepository doNotCallEntryRepository = mock(DoNotCallEntryRepository.class);
        VoiceSessionRepository voiceSessionRepository = mock(VoiceSessionRepository.class);
        OutboundCallPolicyService policy = new OutboundCallPolicyService(doNotCallEntryRepository, voiceSessionRepository, 20, 200, 5, "00:00", "00:01");

        assertThatCode(() -> policy.requireCallAllowedNow(UUID.randomUUID(), "+15551234567", "UTC")).doesNotThrowAnyException();
    }
}
