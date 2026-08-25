-- Google Calendar Integration + Real Appointment Booking phase: (1) a single Google Calendar
-- connection per organization (encrypted OAuth tokens, selected calendar), (2) a short-lived,
-- single-use server-side OAuth state used to defend the callback endpoint, and (3) provider-
-- neutral extensions to the existing appointments table so a booking can record which provider
-- actually fulfilled it.
--
-- RBAC: reuses the existing ORGANIZATION_MANAGE permission (V2, granted OWNER+ADMIN only) for
-- every calendar connect/disconnect/select-calendar mutation -- connecting a third-party calendar
-- is an organization-level integration decision, the same class of authority as organization
-- settings already require, so no new permission code is introduced. Read-only status/list
-- endpoints reuse the existing "any active member can read" pattern (see AgentService).

CREATE TABLE calendar_connections (
    id                              UUID PRIMARY KEY,
    organization_id                 UUID NOT NULL,
    provider                        VARCHAR(30) NOT NULL,
    external_account_id             VARCHAR(255),
    selected_calendar_id            VARCHAR(255),
    selected_calendar_summary       VARCHAR(255),
    selected_calendar_timezone      VARCHAR(100),
    -- Encrypted at the application layer (AES-GCM, see TokenEncryptor/CalendarCredentialStore) --
    -- never plaintext at rest. A decrypted token exists only in memory for the duration of one
    -- provider call and is never persisted, logged, or returned by any API.
    encrypted_access_token          TEXT,
    encrypted_refresh_token         TEXT,
    access_token_expires_at         TIMESTAMPTZ,
    scope                           VARCHAR(500),
    status                          VARCHAR(30) NOT NULL,
    version                         BIGINT NOT NULL DEFAULT 0,
    created_at                      TIMESTAMP NOT NULL,
    updated_at                      TIMESTAMP NOT NULL,
    CONSTRAINT fk_calendar_connections_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    -- One connection per organization per provider -- reconnecting the same provider updates the
    -- existing row (see GoogleOAuthService) rather than creating a second, ambiguous connection.
    CONSTRAINT uq_calendar_connections_organization_provider UNIQUE (organization_id, provider)
);

CREATE TABLE oauth_states (
    id                  UUID PRIMARY KEY,
    organization_id     UUID NOT NULL,
    user_id             BIGINT NOT NULL,
    provider            VARCHAR(30) NOT NULL,
    created_at          TIMESTAMP NOT NULL,
    expires_at          TIMESTAMP NOT NULL,
    -- NULL means "not yet used". Set exactly once, at the moment the callback consumes it, making
    -- the state single-use -- see GoogleOAuthService#handleCallback. No FK to organizations: a
    -- state row must remain readable (to fail closed with a clear message) even if the initiating
    -- organization is deleted mid-flow, and rows are naturally short-lived garbage regardless.
    consumed_at         TIMESTAMP
);
-- id itself is the unpredictable, unguessable state value handed to Google (a random UUID via
-- java.security.SecureRandom -- see UUID.randomUUID()'s own contract), so no separate "state
-- token" column is needed. This index supports the callback's lookup-and-expiry-check.
CREATE INDEX idx_oauth_states_expires_at ON oauth_states (expires_at);

-- Provider-neutral extension: which BookingProvider actually fulfilled this appointment, and (for
-- an externally-fulfilled one) the external system's own identifiers -- never an OAuth token or
-- any other secret. NOT NULL DEFAULT 'INTERNAL' so every appointment already booked by Phase D/E's
-- InternalBookingProvider remains valid without a data backfill.
ALTER TABLE appointments ADD COLUMN provider VARCHAR(30) NOT NULL DEFAULT 'INTERNAL';
ALTER TABLE appointments ADD COLUMN external_event_id VARCHAR(255);
ALTER TABLE appointments ADD COLUMN external_calendar_id VARCHAR(255);
ALTER TABLE appointments ADD COLUMN external_booking_status VARCHAR(50);
