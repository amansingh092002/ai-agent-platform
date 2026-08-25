package com.aiagent.platform.voice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Covers the phase's "lightweight poller, no heavyweight job platform" requirement: no-op when Voice isn't configured, otherwise drains due schedules and never lets one bad row block the rest. */
class OutboundCallSchedulerTest {

    @Test
    void doesNothingAndNeverQueriesTheDatabaseWhenTelephonyIsNotConfigured() {
        OutboundCallScheduleRepository scheduleRepository = mock(OutboundCallScheduleRepository.class);
        OutboundCallService outboundCallService = mock(OutboundCallService.class);
        TelephonyProvider telephonyProvider = mock(TelephonyProvider.class);
        when(telephonyProvider.isConfigured()).thenReturn(false);
        OutboundCallScheduler scheduler = new OutboundCallScheduler(scheduleRepository, outboundCallService, telephonyProvider);

        scheduler.pollAndProcessDueSchedules();

        verifyNoInteractions(scheduleRepository);
        verifyNoInteractions(outboundCallService);
    }

    @Test
    void whenConfiguredItAttemptsEveryDueSchedule() {
        OutboundCallScheduleRepository scheduleRepository = mock(OutboundCallScheduleRepository.class);
        OutboundCallService outboundCallService = mock(OutboundCallService.class);
        TelephonyProvider telephonyProvider = mock(TelephonyProvider.class);
        when(telephonyProvider.isConfigured()).thenReturn(true);
        OutboundCallSchedule first = new OutboundCallSchedule();
        OutboundCallSchedule second = new OutboundCallSchedule();
        when(scheduleRepository.findByStatusInAndScheduledAtLessThanEqualOrderByScheduledAtAsc(anyList(), any(LocalDateTime.class)))
                .thenReturn(List.of(first, second));
        OutboundCallScheduler scheduler = new OutboundCallScheduler(scheduleRepository, outboundCallService, telephonyProvider);

        scheduler.pollAndProcessDueSchedules();

        verify(outboundCallService).attemptCall(first);
        verify(outboundCallService).attemptCall(second);
    }

    @Test
    void aFailureAttemptingOneScheduleDoesNotPreventTheOthersFromBeingProcessed() {
        OutboundCallScheduleRepository scheduleRepository = mock(OutboundCallScheduleRepository.class);
        OutboundCallService outboundCallService = mock(OutboundCallService.class);
        TelephonyProvider telephonyProvider = mock(TelephonyProvider.class);
        when(telephonyProvider.isConfigured()).thenReturn(true);
        OutboundCallSchedule broken = new OutboundCallSchedule();
        OutboundCallSchedule healthy = new OutboundCallSchedule();
        when(scheduleRepository.findByStatusInAndScheduledAtLessThanEqualOrderByScheduledAtAsc(anyList(), any(LocalDateTime.class)))
                .thenReturn(List.of(broken, healthy));
        org.mockito.Mockito.doThrow(new RuntimeException("boom")).when(outboundCallService).attemptCall(broken);
        OutboundCallScheduler scheduler = new OutboundCallScheduler(scheduleRepository, outboundCallService, telephonyProvider);

        scheduler.pollAndProcessDueSchedules();

        verify(outboundCallService, times(1)).attemptCall(broken);
        verify(outboundCallService, times(1)).attemptCall(healthy);
    }

    @Test
    void withNoDueSchedulesItAttemptsNothing() {
        OutboundCallScheduleRepository scheduleRepository = mock(OutboundCallScheduleRepository.class);
        OutboundCallService outboundCallService = mock(OutboundCallService.class);
        TelephonyProvider telephonyProvider = mock(TelephonyProvider.class);
        when(telephonyProvider.isConfigured()).thenReturn(true);
        when(scheduleRepository.findByStatusInAndScheduledAtLessThanEqualOrderByScheduledAtAsc(anyList(), any(LocalDateTime.class)))
                .thenReturn(List.of());
        OutboundCallScheduler scheduler = new OutboundCallScheduler(scheduleRepository, outboundCallService, telephonyProvider);

        scheduler.pollAndProcessDueSchedules();

        verify(outboundCallService, never()).attemptCall(any());
    }
}
