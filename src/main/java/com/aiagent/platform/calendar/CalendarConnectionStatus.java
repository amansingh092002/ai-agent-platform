package com.aiagent.platform.calendar;

/**
 * The lifecycle of one organization's connection to an external calendar provider. {@link
 * #NOT_CONNECTED} is never persisted -- it is the implicit state {@code BookingProviderResolver}
 * reports when no {@link OrganizationCalendarConnection} row exists at all for an organization,
 * kept here only so callers have one enum covering all four states the phase's spec calls out.
 */
public enum CalendarConnectionStatus {
    /** No connection row exists yet. Booking silently and correctly falls back to the internal provider -- this is the documented default, not a degraded state. */
    NOT_CONNECTED,
    /** A connection exists with a currently-usable (or refreshable) token and a selected calendar. */
    CONNECTED,
    /** A connection exists but its refresh token is invalid/revoked, or another unrecoverable provider failure occurred -- requires the organization to reconnect. Never silently falls back to the internal provider, since that would hide a real integration problem. */
    ERROR,
    /** The organization explicitly disconnected Google Calendar. Booking falls back to the internal provider, same as {@link #NOT_CONNECTED}, but the row (and its last-known account email) is kept for a friendlier reconnect UI. */
    DISCONNECTED
}
