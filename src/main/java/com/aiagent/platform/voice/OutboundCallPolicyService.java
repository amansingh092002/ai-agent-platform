package com.aiagent.platform.voice;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Every outbound-calling safeguard in one place -- see the phase's own explicit "do not allow
 * unrestricted outbound calling" requirement. Checked before EVERY outbound attempt, scheduled or
 * immediate ("Call Now"), by {@code OutboundCallService} -- never bypassable from any other entry
 * point, since there is only one.
 */
@Service
public class OutboundCallPolicyService {

    private static final List<VoiceSessionStatus> IN_FLIGHT_STATUSES =
            List.of(VoiceSessionStatus.RINGING, VoiceSessionStatus.CONNECTED, VoiceSessionStatus.IN_PROGRESS, VoiceSessionStatus.WAITING);

    private final DoNotCallEntryRepository doNotCallEntryRepository;
    private final VoiceSessionRepository voiceSessionRepository;
    private final int maxCallsPerOrgPerHour;
    private final int maxCallsPerOrgPerDay;
    private final int maxConcurrentCallsPerOrg;
    private final LocalTime defaultQuietHoursStart;
    private final LocalTime defaultQuietHoursEnd;

    public OutboundCallPolicyService(
            DoNotCallEntryRepository doNotCallEntryRepository,
            VoiceSessionRepository voiceSessionRepository,
            @Value("${app.voice.outbound.max-calls-per-organization-per-hour:20}") int maxCallsPerOrgPerHour,
            @Value("${app.voice.outbound.max-calls-per-organization-per-day:200}") int maxCallsPerOrgPerDay,
            @Value("${app.voice.outbound.max-concurrent-calls-per-organization:5}") int maxConcurrentCallsPerOrg,
            @Value("${app.voice.outbound.default-quiet-hours-start:20:00}") String defaultQuietHoursStart,
            @Value("${app.voice.outbound.default-quiet-hours-end:09:00}") String defaultQuietHoursEnd) {
        this.doNotCallEntryRepository = doNotCallEntryRepository;
        this.voiceSessionRepository = voiceSessionRepository;
        this.maxCallsPerOrgPerHour = maxCallsPerOrgPerHour;
        this.maxCallsPerOrgPerDay = maxCallsPerOrgPerDay;
        this.maxConcurrentCallsPerOrg = maxConcurrentCallsPerOrg;
        this.defaultQuietHoursStart = LocalTime.parse(defaultQuietHoursStart);
        this.defaultQuietHoursEnd = LocalTime.parse(defaultQuietHoursEnd);
    }

    /** Throws a safe, generic {@link OutboundCallPolicyViolationException}/{@link DoNotCallException} the instant any safeguard fails -- callers never need to distinguish which one fired to react correctly (retry later vs. never retry). */
    public void requireCallAllowedNow(UUID organizationId, String phoneNumber, String timezone) {
        if (doNotCallEntryRepository.existsByOrganizationIdAndPhoneNumber(organizationId, phoneNumber)) {
            throw new DoNotCallException();
        }
        if (!voiceSessionRepository.findByOrganizationIdAndPhoneNumberAndStatusIn(organizationId, phoneNumber, IN_FLIGHT_STATUSES).isEmpty()) {
            throw new OutboundCallPolicyViolationException("A call to this number is already in progress");
        }
        long concurrentCalls = countConcurrentCalls(organizationId);
        if (concurrentCalls >= maxConcurrentCallsPerOrg) {
            throw new OutboundCallPolicyViolationException("This organization has reached its maximum number of concurrent calls");
        }
        long callsThisHour = voiceSessionRepository.countByOrganizationIdAndDirectionAndCreatedAtAfter(
                organizationId, CallDirection.OUTBOUND, LocalDateTime.now().minusHours(1));
        if (callsThisHour >= maxCallsPerOrgPerHour) {
            throw new OutboundCallPolicyViolationException("This organization has reached its hourly outbound call limit");
        }
        long callsToday = voiceSessionRepository.countByOrganizationIdAndDirectionAndCreatedAtAfter(
                organizationId, CallDirection.OUTBOUND, LocalDateTime.now().minusDays(1));
        if (callsToday >= maxCallsPerOrgPerDay) {
            throw new OutboundCallPolicyViolationException("This organization has reached its daily outbound call limit");
        }
        if (isQuietHours(timezone)) {
            throw new OutboundCallPolicyViolationException("Outbound calls are not allowed during quiet hours for this number's timezone");
        }
    }

    private long countConcurrentCalls(UUID organizationId) {
        return voiceSessionRepository.countByOrganizationIdAndDirectionAndStatusIn(organizationId, CallDirection.OUTBOUND, IN_FLIGHT_STATUSES);
    }

    /** Uses the target customer's timezone where reliably known (see the phase's own explicit requirement) -- falls back to the platform-wide default window (configurable, see {@code app.voice.outbound.*}) when the timezone is missing or unparseable, never silently skipping the check. */
    private boolean isQuietHours(String timezone) {
        ZoneId zone;
        try {
            zone = timezone != null && !timezone.isBlank() ? ZoneId.of(timezone) : ZoneId.of("UTC");
        } catch (java.time.DateTimeException ex) {
            zone = ZoneId.of("UTC");
        }
        LocalTime now = ZonedDateTime.now(zone).toLocalTime();
        if (defaultQuietHoursStart.isBefore(defaultQuietHoursEnd)) {
            return !now.isBefore(defaultQuietHoursStart) && now.isBefore(defaultQuietHoursEnd);
        }
        return !now.isBefore(defaultQuietHoursStart) || now.isBefore(defaultQuietHoursEnd);
    }
}
