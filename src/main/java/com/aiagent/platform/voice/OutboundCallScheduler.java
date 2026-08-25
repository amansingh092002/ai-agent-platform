package com.aiagent.platform.voice;

import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The entire outbound-call "job platform" this phase needs -- a lightweight {@code @Scheduled}
 * poller reading {@link OutboundCallSchedule} rows straight from Postgres (see that entity's
 * Javadoc: no Quartz, no separate job queue service). A genuine no-op whenever {@link
 * TelephonyProvider} is not configured, which is the default in every test context and in local
 * development with no Twilio credentials set -- this task is always registered ({@code
 * @EnableScheduling} on the main application class), but does nothing until Voice is actually
 * configured.
 */
@Component
public class OutboundCallScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboundCallScheduler.class);
    private static final List<OutboundCallScheduleStatus> DUE_STATUSES =
            List.of(OutboundCallScheduleStatus.SCHEDULED, OutboundCallScheduleStatus.RETRY_PENDING);

    private final OutboundCallScheduleRepository scheduleRepository;
    private final OutboundCallService outboundCallService;
    private final TelephonyProvider telephonyProvider;

    public OutboundCallScheduler(
            OutboundCallScheduleRepository scheduleRepository, OutboundCallService outboundCallService, TelephonyProvider telephonyProvider) {
        this.scheduleRepository = scheduleRepository;
        this.outboundCallService = outboundCallService;
        this.telephonyProvider = telephonyProvider;
    }

    @Scheduled(fixedDelayString = "${app.voice.outbound.poll-interval-seconds:30}000")
    public void pollAndProcessDueSchedules() {
        if (!telephonyProvider.isConfigured()) {
            return;
        }
        List<OutboundCallSchedule> due = scheduleRepository.findByStatusInAndScheduledAtLessThanEqualOrderByScheduledAtAsc(
                DUE_STATUSES, LocalDateTime.now());
        for (OutboundCallSchedule schedule : due) {
            try {
                outboundCallService.attemptCall(schedule);
            } catch (RuntimeException ex) {
                log.error("Unexpected failure processing outbound call schedule scheduleId={}", schedule.getId(), ex);
            }
        }
    }
}
