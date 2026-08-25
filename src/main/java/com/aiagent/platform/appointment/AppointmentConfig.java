package com.aiagent.platform.appointment;

import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.Set;

/**
 * Per-agent business rules for appointment availability/booking -- timezone, business hours,
 * slot length, and working days. Resolved from the {@code check_availability} tool's own {@code
 * AgentTool.configurationJson} (see {@code AppointmentConfigResolver}) and shared by both {@code
 * check_availability} and {@code book_appointment} so the two can never disagree about what
 * counts as a bookable time -- see {@code AppointmentConfigResolver}'s Javadoc for why
 * configuration lives under one tool name rather than being duplicated across both.
 *
 * <p>Deliberately no recurrence rules, holidays, or per-day overrides -- this is the minimal
 * foundation the phase asked for, not a full scheduling system.
 */
public record AppointmentConfig(String timezone, int businessStartHour, int businessEndHour, int slotDurationMinutes, Set<DayOfWeek> workingDays) {

    public static AppointmentConfig defaults() {
        return new AppointmentConfig("UTC", 9, 17, 30, EnumSet.of(
                DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY));
    }
}
