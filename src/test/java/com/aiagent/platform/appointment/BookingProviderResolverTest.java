package com.aiagent.platform.appointment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aiagent.platform.calendar.CalendarConnectionStatus;
import com.aiagent.platform.calendar.CalendarProvider;
import com.aiagent.platform.calendar.OrganizationCalendarConnection;
import com.aiagent.platform.calendar.OrganizationCalendarConnectionRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Plain unit test -- no Spring context. Proves the resolution rule the whole booking flow depends on: which provider is used, and which honest status accompanies that choice. */
class BookingProviderResolverTest {

    private final BookingProvider internal = fakeProvider(BookingProviderType.INTERNAL);
    private final BookingProvider google = fakeProvider(BookingProviderType.GOOGLE);
    private final OrganizationCalendarConnectionRepository connectionRepository = mock(OrganizationCalendarConnectionRepository.class);
    private final BookingProviderResolver resolver =
            new BookingProviderResolver(List.of(internal, google), connectionRepository);

    private BookingProvider fakeProvider(BookingProviderType type) {
        BookingProvider provider = mock(BookingProvider.class);
        when(provider.getProviderType()).thenReturn(type);
        return provider;
    }

    private OrganizationCalendarConnection connection(CalendarConnectionStatus status, String selectedCalendarId) {
        OrganizationCalendarConnection connection = new OrganizationCalendarConnection();
        connection.setStatus(status);
        connection.setSelectedCalendarId(selectedCalendarId);
        return connection;
    }

    @Test
    void noConnectionAtAllFallsBackToInternalAsNotConnected() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).thenReturn(Optional.empty());

        BookingProviderResolution resolution = resolver.resolve(organizationId);

        assertThat(resolution.provider()).isSameAs(internal);
        assertThat(resolution.status()).isEqualTo(CalendarConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void connectedWithASelectedCalendarUsesGoogle() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE))
                .thenReturn(Optional.of(connection(CalendarConnectionStatus.CONNECTED, "primary")));

        BookingProviderResolution resolution = resolver.resolve(organizationId);

        assertThat(resolution.provider()).isSameAs(google);
        assertThat(resolution.status()).isEqualTo(CalendarConnectionStatus.CONNECTED);
    }

    @Test
    void connectedButNoCalendarSelectedYetFallsBackToInternalRatherThanErroring() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE))
                .thenReturn(Optional.of(connection(CalendarConnectionStatus.CONNECTED, null)));

        BookingProviderResolution resolution = resolver.resolve(organizationId);

        assertThat(resolution.provider()).isSameAs(internal);
        assertThat(resolution.status()).isEqualTo(CalendarConnectionStatus.NOT_CONNECTED);
    }

    @Test
    void anErrorStatusReportsErrorEvenThoughAUsableProviderIsAlsoReturnedDefensively() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE))
                .thenReturn(Optional.of(connection(CalendarConnectionStatus.ERROR, "primary")));

        BookingProviderResolution resolution = resolver.resolve(organizationId);

        assertThat(resolution.status()).isEqualTo(CalendarConnectionStatus.ERROR);
    }

    @Test
    void disconnectedFallsBackToInternalAndHonestlyReportsDisconnected() {
        UUID organizationId = UUID.randomUUID();
        when(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE))
                .thenReturn(Optional.of(connection(CalendarConnectionStatus.DISCONNECTED, "primary")));

        BookingProviderResolution resolution = resolver.resolve(organizationId);

        assertThat(resolution.provider()).isSameAs(internal);
        assertThat(resolution.status()).isEqualTo(CalendarConnectionStatus.DISCONNECTED);
    }
}
