package com.aiagent.platform.appointment;

import com.aiagent.platform.calendar.CalendarConnectionStatus;

/**
 * The result of resolving which {@link BookingProvider} should actually handle one organization's
 * appointment request right now, plus the underlying connection status that drove that choice --
 * see {@link BookingProviderResolver}. {@code status} lets {@link AppointmentService}
 * distinguish an honest fallback ({@link CalendarConnectionStatus#NOT_CONNECTED}/{@link
 * CalendarConnectionStatus#DISCONNECTED}, where using {@code InternalBookingProvider} is the
 * documented, correct default) from a real problem ({@link CalendarConnectionStatus#ERROR}, which
 * must surface a clear, actionable failure instead of silently booking somewhere the customer
 * never agreed to).
 */
public record BookingProviderResolution(BookingProvider provider, CalendarConnectionStatus status) {
}
