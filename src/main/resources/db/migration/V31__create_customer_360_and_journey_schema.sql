-- Phase Q: Customer 360 + Cross-Channel Journey Automation. Purely additive: one new nullable
-- FK column on the existing leads table, plus six new tables. V1-V30 are never modified.

-- ============================================================================
-- Customer 360: a channel-agnostic anchor row + one row per verified/observed
-- channel-native identity. Never replaces Lead/Conversation/Memory -- see
-- CustomerChannelIdentity's Javadoc for the narrow, phone-based trusted-match
-- rule this schema supports (never a name/email-based auto-merge).
-- ============================================================================

CREATE TABLE customers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    display_name VARCHAR(200),
    primary_lead_id UUID,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_customers_organization_id ON customers (organization_id);

CREATE TABLE customer_channel_identities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    customer_id UUID NOT NULL REFERENCES customers (id) ON DELETE CASCADE,
    channel VARCHAR(30) NOT NULL,
    external_identity VARCHAR(255) NOT NULL,
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    reachable BOOLEAN NOT NULL DEFAULT TRUE,
    opted_out BOOLEAN NOT NULL DEFAULT FALSE,
    last_verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_customer_channel_identities_org_channel_identity UNIQUE (organization_id, channel, external_identity)
);
CREATE INDEX idx_customer_channel_identities_customer_id ON customer_channel_identities (customer_id);

ALTER TABLE leads ADD COLUMN customer_id UUID REFERENCES customers (id) ON DELETE SET NULL;
CREATE INDEX idx_leads_customer_id ON leads (customer_id);

-- ============================================================================
-- Journey definition (mutable "live" definition) + steps.
-- ============================================================================

CREATE TABLE customer_journeys (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    trigger_type VARCHAR(40) NOT NULL,
    default_agent_id UUID NOT NULL REFERENCES agents (id) ON DELETE CASCADE,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    max_duration_minutes INTEGER NOT NULL DEFAULT 43200,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_customer_journeys_org_trigger_enabled ON customer_journeys (organization_id, trigger_type, enabled);

-- step_id here is an application-assigned stable UUID (not gen_random_uuid()'s own PK identity
-- alone) so JourneyExecution.steps_snapshot can reference the same id forever, even after this
-- live row is edited/replaced -- see JourneyExecution's Javadoc for why versioning works this way.
CREATE TABLE journey_steps (
    id UUID PRIMARY KEY,
    journey_id UUID NOT NULL REFERENCES customer_journeys (id) ON DELETE CASCADE,
    step_order INTEGER NOT NULL,
    step_type VARCHAR(30) NOT NULL,
    preferred_channel VARCHAR(30),
    fallback_channels JSONB,
    wait_minutes INTEGER,
    purpose VARCHAR(1000),
    target_stage VARCHAR(30),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_journey_steps_journey_order UNIQUE (journey_id, step_order)
);
CREATE INDEX idx_journey_steps_journey_id ON journey_steps (journey_id);

-- ============================================================================
-- Journey execution -- one customer's run through one journey. steps_snapshot
-- freezes the step definitions as they existed when the execution started, so
-- a later edit to customer_journeys/journey_steps can NEVER retroactively
-- change an already-running execution's behavior (section 59's determinism
-- requirement) -- the runner always reads from this column, never a live join.
-- ============================================================================

CREATE TABLE journey_executions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    journey_id UUID NOT NULL REFERENCES customer_journeys (id) ON DELETE CASCADE,
    journey_version BIGINT NOT NULL,
    steps_snapshot JSONB NOT NULL,
    customer_id UUID REFERENCES customers (id) ON DELETE SET NULL,
    lead_id UUID REFERENCES leads (id) ON DELETE SET NULL,
    agent_id UUID NOT NULL REFERENCES agents (id) ON DELETE CASCADE,
    source_channel VARCHAR(30) NOT NULL,
    primary_channel VARCHAR(30) NOT NULL,
    stage VARCHAR(30) NOT NULL DEFAULT 'NEW',
    current_step_order INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL,
    next_run_at TIMESTAMP,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    transition_count INTEGER NOT NULL DEFAULT 0,
    timezone VARCHAR(50) NOT NULL DEFAULT 'UTC',
    started_at TIMESTAMP NOT NULL DEFAULT now(),
    expires_at TIMESTAMP NOT NULL,
    last_customer_reply_at TIMESTAMP,
    ended_reason VARCHAR(60),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_journey_executions_status_next_run ON journey_executions (status, next_run_at);
CREATE INDEX idx_journey_executions_org_status ON journey_executions (organization_id, status);
CREATE INDEX idx_journey_executions_journey_id ON journey_executions (journey_id);
CREATE INDEX idx_journey_executions_customer_id ON journey_executions (customer_id);

-- One active journey run per (journey, lead) -- a duplicate LEAD_CREATED trigger delivery must
-- never start a second concurrent execution for the same lead (idempotent trigger handling,
-- mirroring outcome_events' own "at most one row per trusted transition" rule).
CREATE UNIQUE INDEX uq_journey_executions_journey_lead ON journey_executions (journey_id, lead_id) WHERE lead_id IS NOT NULL;

-- ============================================================================
-- One row per concrete outbound action attempt -- the idempotency key from
-- section 30 (organizationId + executionId + stepId + attempt uniquely
-- identifies one action attempt) AND the audit trail section 39 asks for
-- (selected channel, reason, fallback, outcome) in one place.
-- ============================================================================

CREATE TABLE journey_action_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    execution_id UUID NOT NULL REFERENCES journey_executions (id) ON DELETE CASCADE,
    step_id UUID NOT NULL,
    attempt_number INTEGER NOT NULL,
    requested_channel VARCHAR(30) NOT NULL,
    selected_channel VARCHAR(30),
    decision VARCHAR(30) NOT NULL,
    reason_code VARCHAR(60),
    fallback_attempted BOOLEAN NOT NULL DEFAULT FALSE,
    outcome VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_journey_action_attempts_execution_step_attempt UNIQUE (execution_id, step_id, attempt_number)
);
CREATE INDEX idx_journey_action_attempts_execution_id ON journey_action_attempts (execution_id);

-- ============================================================================
-- Generic lead intake credential -- see section 19: a caller must never be
-- able to choose organizationId/agentId itself. One bearer secret per
-- organization; only its SHA-256 digest is stored (a high-entropy random
-- secret does not need a salted/slow hash the way a human password does --
-- see LeadIntakeCredentialService's Javadoc), indexed for O(1) lookup by the
-- exact digest the request presents, since the caller never states which
-- organization it is.
-- ============================================================================

CREATE TABLE lead_intake_credentials (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    default_agent_id UUID NOT NULL REFERENCES agents (id) ON DELETE CASCADE,
    hashed_api_key VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ENABLED',
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uq_lead_intake_credentials_organization UNIQUE (organization_id),
    CONSTRAINT uq_lead_intake_credentials_hashed_api_key UNIQUE (hashed_api_key)
);

-- ============================================================================
-- RBAC: two new permissions -- JOURNEY_VIEW (read journeys/executions/
-- Customer 360, seeded like ANALYTICS_VIEW to every role including VIEWER)
-- and JOURNEY_MANAGE (create/edit/enable/disable journeys, manage lead-intake
-- credentials, OWNER/ADMIN only, mirroring ORGANIZATION_MANAGE's scoping).
-- No separate CUSTOMER_VIEW permission -- Customer 360 read access reuses
-- JOURNEY_VIEW (see the phase's own "reuse existing permissions" guidance).
-- ============================================================================

INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'JOURNEY_VIEW', 'View customer journeys, journey executions, and Customer 360 profiles', now(), now()),
    (gen_random_uuid(), 'JOURNEY_MANAGE', 'Create, edit, enable/disable customer journeys and manage lead intake credentials', now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER')
  AND p.code = 'JOURNEY_VIEW';

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN')
  AND p.code = 'JOURNEY_MANAGE';
