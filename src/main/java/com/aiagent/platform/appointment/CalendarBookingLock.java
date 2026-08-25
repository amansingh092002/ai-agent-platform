package com.aiagent.platform.appointment;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/**
 * Serializes concurrent Google Calendar booking attempts for the same organization using a
 * Postgres session-scoped advisory lock ({@code pg_advisory_lock}/{@code pg_advisory_unlock}) --
 * NOT a {@code pg_advisory_xact_lock}, and deliberately obtained from a dedicated JDBC {@link
 * Connection} taken directly from the {@link DataSource}, never Hibernate's transaction-bound
 * connection. That distinction matters: {@link #withLock} wraps the slow Google Calendar network
 * call (recheck-then-insert-event), and this codebase's established rule is that a database
 * transaction must never be held open across a slow external call (see {@code ApprovalService}'s
 * pause/resume design) -- a transaction-scoped lock would force exactly that.
 *
 * <p>This only serializes concurrent booking attempts made through THIS application (across
 * multiple instances, since the lock lives in Postgres, not in-process memory). It cannot prevent
 * a race against someone booking the same slot directly in the Google Calendar UI outside this
 * application -- Google itself has no atomic "insert only if free" API. The mandatory free/busy
 * recheck immediately before {@code events.insert} (see {@code GoogleCalendarBookingProvider})
 * is what catches that case, reporting a safe booking-conflict result rather than a false success.
 */
@Component
public class CalendarBookingLock {

    private final DataSource dataSource;

    public CalendarBookingLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public <T> T withLock(UUID organizationId, Supplier<T> action) {
        long key = organizationId.getMostSignificantBits() ^ organizationId.getLeastSignificantBits();
        try (Connection connection = dataSource.getConnection()) {
            acquire(connection, key);
            try {
                return action.get();
            } finally {
                release(connection, key);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to acquire the calendar booking lock", ex);
        }
    }

    private void acquire(Connection connection, long key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_lock(?)")) {
            statement.setLong(1, key);
            statement.execute();
        }
    }

    private void release(Connection connection, long key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
            statement.setLong(1, key);
            statement.execute();
        }
    }
}
