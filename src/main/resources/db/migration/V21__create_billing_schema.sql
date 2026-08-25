-- Billing + Stripe Integration phase: one billing/subscription record per organization
-- (organization_billing), and an idempotency ledger for inbound Stripe webhook events
-- (stripe_webhook_events). Stripe is the payment/subscription authority; this schema is this
-- application's own record of that state, kept in sync by verified webhook events (see
-- StripeWebhookService) -- never trusted directly from a client request.
--
-- Plan-driven usage limits (monthly requests/tokens) are NOT a new table -- they are applied to
-- the EXISTING organization_llm_quotas row (see V7/V9), reusing LlmUsageGuard's already-proven,
-- race-safe reservation logic unchanged. See BillingService#applyPlanLimits.
--
-- RBAC: reuses the existing ORGANIZATION_MANAGE permission (V2, granted OWNER+ADMIN only) for
-- every billing mutation (checkout/portal/cancel), exactly like Google Calendar/HubSpot's own
-- connection endpoints. No new permission codes are introduced.

CREATE TABLE organization_billing (
    id                      UUID PRIMARY KEY,
    organization_id         UUID NOT NULL,
    plan                    VARCHAR(30) NOT NULL,
    subscription_status     VARCHAR(30) NOT NULL,
    stripe_customer_id      VARCHAR(255),
    stripe_subscription_id  VARCHAR(255),
    stripe_price_id         VARCHAR(255),
    current_period_start    TIMESTAMPTZ,
    current_period_end      TIMESTAMPTZ,
    cancel_at_period_end    BOOLEAN NOT NULL DEFAULT FALSE,
    trial_end               TIMESTAMPTZ,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMP NOT NULL,
    updated_at              TIMESTAMP NOT NULL,
    CONSTRAINT fk_organization_billing_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    -- One billing record per organization -- BillingService always finds-or-creates this row,
    -- never inserts a second one.
    CONSTRAINT uq_organization_billing_organization UNIQUE (organization_id),
    -- A given Stripe customer/subscription must map to at most one organization -- prevents two
    -- organizations from ever being reconciled against the same Stripe subscription (e.g. a
    -- replayed/misrouted webhook). NULL values (an organization that never checked out) are
    -- unconstrained by a unique index in Postgres, which is the desired behavior here.
    CONSTRAINT uq_organization_billing_stripe_customer UNIQUE (stripe_customer_id),
    CONSTRAINT uq_organization_billing_stripe_subscription UNIQUE (stripe_subscription_id)
);

CREATE TABLE stripe_webhook_events (
    id              UUID PRIMARY KEY,
    stripe_event_id VARCHAR(255) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    status          VARCHAR(30) NOT NULL,
    received_at     TIMESTAMP NOT NULL,
    processed_at    TIMESTAMP,
    failure_reason  VARCHAR(500),
    -- A duplicate Stripe delivery of the same event id must never be processed twice -- this
    -- constraint is the actual idempotency guard (see StripeWebhookService), not merely an index;
    -- the application-level check-then-insert is a fast path, this is what makes it race-free.
    CONSTRAINT uq_stripe_webhook_events_stripe_event_id UNIQUE (stripe_event_id)
);
