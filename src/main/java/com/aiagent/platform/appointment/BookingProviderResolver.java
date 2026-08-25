package com.aiagent.platform.appointment;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.CalendarProvider;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;
import com.aiagent.platform.calendar.OrganizationCalendarConnectionRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Chooses which {@link BookingProvider} an organization's availability/booking request should use
 * right now -- {@link AppointmentService} calls this on every single request, never caching or
 * pinning the result, which is what lets a paused-then-approved booking (see {@code
 * ApprovalService}) naturally re-observe a calendar disconnected (or reconnected) in the meantime
 * without any calendar-specific code inside the approval flow itself.
 *
 * <p>Resolution rule (matches the phase's own explicit default): an organization with no Google
 * connection, an explicitly {@link CalendarConnectionStatus#DISCONNECTED} one, or a {@link
 * CalendarConnectionStatus#CONNECTED} one that has not yet had a calendar selected all fall back
 * to {@link InternalBookingProvider} -- this is the documented default, not a lie, since {@link
 * BookingProviderResolution#status()} still honestly reports which of those applied. Only {@link
 * CalendarConnectionStatus#ERROR} (a broken/revoked connection) is treated as a real problem: the
 * resolution still carries a usable provider defensively, but {@link AppointmentService} checks
 * {@code status() == ERROR} first and never actually invokes it, surfacing a clear, actionable
 * failure instead of silently booking through the internal provider a customer never agreed to.
 */
@Component
public class BookingProviderResolver {

    private final Map<BookingProviderType, BookingProvider> providersByType;
    private final OrganizationCalendarConnectionRepository connectionRepository;

    public BookingProviderResolver(List<BookingProvider> providers, OrganizationCalendarConnectionRepository connectionRepository) {
        this.providersByType = providers.stream()
                .collect(Collectors.toMap(BookingProvider::getProviderType, Function.identity()));
        this.connectionRepository = connectionRepository;
    }

    public BookingProviderResolution resolve(UUID organizationId) {
        Optional<OrganizationCalendarConnection> connection =
                connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE);
        if (connection.isEmpty()) {
            return new BookingProviderResolution(internal(), CalendarConnectionStatus.NOT_CONNECTED);
        }

        OrganizationCalendarConnection existing = connection.get();
        return switch (existing.getStatus()) {
            case CONNECTED -> existing.getSelectedCalendarId() != null
                    ? new BookingProviderResolution(google(), CalendarConnectionStatus.CONNECTED)
                    : new BookingProviderResolution(internal(), CalendarConnectionStatus.NOT_CONNECTED);
            case ERROR -> new BookingProviderResolution(internal(), CalendarConnectionStatus.ERROR);
            // NOT_CONNECTED is never actually persisted on a row (see CalendarConnectionStatus's
            // Javadoc) -- this arm exists only so the switch is exhaustive over the enum.
            case DISCONNECTED, NOT_CONNECTED -> new BookingProviderResolution(internal(), CalendarConnectionStatus.DISCONNECTED);
        };
    }

    private BookingProvider internal() {
        return providersByType.get(BookingProviderType.INTERNAL);
    }

    private BookingProvider google() {
        return providersByType.get(BookingProviderType.GOOGLE);
    }
}
