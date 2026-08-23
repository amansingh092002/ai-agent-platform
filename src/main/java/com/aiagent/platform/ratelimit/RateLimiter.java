package com.aiagent.platform.ratelimit;

import java.time.Duration;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Atomic fixed-window rate limiter backed by Postgres (see the V11 migration's comment for why
 * Postgres rather than the unwired Redis dependency). A single UPSERT statement both reads and
 * atomically increments-or-resets the counter for a key in one round-trip, so concurrent
 * requests for the SAME key -- including from different application instances, since they all
 * share this one table -- never race: Postgres's row-level locking on the {@code ON CONFLICT}
 * path serializes them exactly like a {@code SELECT ... FOR UPDATE} would.
 *
 * <p>Every call to {@link #tryAcquire} counts toward the window, whether it returns {@code true}
 * or {@code false} -- once a key is over its limit, every further call within the same window is
 * also rejected (the counter keeps climbing, but the comparison against {@code limit} stays
 * {@code false} regardless of the exact value), matching how a Redis {@code INCR}-based limiter
 * would behave.
 */
@Component
public class RateLimiter {

    private static final String UPSERT_SQL = """
            INSERT INTO rate_limit_counters (rate_limit_key, request_count, window_start)
            VALUES (?, 1, ?)
            ON CONFLICT (rate_limit_key) DO UPDATE SET
                request_count = CASE WHEN rate_limit_counters.window_start <= ? THEN 1
                                      ELSE rate_limit_counters.request_count + 1 END,
                window_start = CASE WHEN rate_limit_counters.window_start <= ? THEN ?
                                     ELSE rate_limit_counters.window_start END
            RETURNING request_count
            """;

    private final JdbcTemplate jdbcTemplate;

    public RateLimiter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Increments {@code key}'s counter for the current fixed window (starting a fresh window if
     * the previous one has expired) and returns whether the resulting count is still within
     * {@code limit}.
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStartThreshold = now.minus(window);
        Integer count = jdbcTemplate.queryForObject(
                UPSERT_SQL, Integer.class, key, now, windowStartThreshold, windowStartThreshold, now);
        return count != null && count <= limit;
    }
}
