-- Production Hardening: Rate Limiting phase.
--
-- Backs a simple, atomic fixed-window rate limiter for the small set of unauthenticated,
-- abuse-prone endpoints (login, register, forgot-password, public chat) that must work
-- correctly across multiple application instances.
--
-- Redis (spring-boot-starter-data-redis) is already a dependency in this project, but it is
-- not actually wired or configured anywhere: no connection settings exist in any of the three
-- application*.yaml profiles, no code references it, and no Redis server is installed/running
-- in any environment this project has been developed or deployed in. Standing one up purely for
-- this feature would be new operational infrastructure (a service to run, secure, and monitor
-- that doesn't otherwise exist in this project's story), not "using what's already there" --
-- exactly the "unnecessary architecture change" this phase was told to avoid. Postgres, by
-- contrast, is already the one piece of shared, multi-instance-safe infrastructure every part of
-- this application depends on and that every environment (local, CI, prod) already provisions.
-- Reusing it here via a single atomic UPSERT per check (see RateLimiter.java) implements the
-- exact same fixed-window-counter algorithm a Redis INCR+EXPIRE-based limiter would use, just
-- backed by a store that is genuinely already wired.
CREATE TABLE rate_limit_counters (
    rate_limit_key  VARCHAR(255) PRIMARY KEY,
    request_count   INTEGER NOT NULL,
    window_start    TIMESTAMP NOT NULL
);
-- No secondary index needed: every access is a primary-key UPSERT keyed on rate_limit_key.
-- Rows for keys that stop being used are never deleted, so this table grows slowly over a long
-- enough period (one row per distinct client-IP/endpoint combination ever seen) -- acceptable
-- for this phase given the tiny row size; a long-lived production deployment should add a
-- periodic cleanup job (e.g. DELETE FROM rate_limit_counters WHERE window_start < now() - interval '1 day').
