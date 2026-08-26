-- Phase O: Outcome Analytics + Business Impact. One new append-only fact table (outcome_events)
-- plus one lazily-provisioned per-organization config table (organization_outcome_value_config,
-- mirroring organization_billing/organization_guardrail_policies' own "created only on first
-- write" pattern) -- no existing table's pre-existing columns touched. V1-V27 are never modified.

CREATE TABLE outcome_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    conversation_id UUID,
    channel VARCHAR(30),
    outcome_type VARCHAR(40) NOT NULL,
    outcome_status VARCHAR(20) NOT NULL,
    source_type VARCHAR(40) NOT NULL,
    source_id UUID NOT NULL,
    occurred_at TIMESTAMP NOT NULL,
    metadata JSONB,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

-- The idempotency guard section 34/36 requires: at most one row per (organization, outcome type,
-- source entity) -- e.g. one LEAD_CREATED per lead, one APPOINTMENT_BOOKED per appointment, a
-- SEPARATE one APPOINTMENT_COMPLETED per appointment (different outcome_type, same source row).
-- A retry that observes the same trusted domain transition again is a silent no-op, never a
-- duplicate, via the native ON CONFLICT DO NOTHING upsert in OutcomeEventRepository.
CREATE UNIQUE INDEX uq_outcome_events_org_type_source ON outcome_events (organization_id, outcome_type, source_type, source_id);

CREATE INDEX idx_outcome_events_org_occurred ON outcome_events (organization_id, occurred_at);
CREATE INDEX idx_outcome_events_org_agent_occurred ON outcome_events (organization_id, agent_id, occurred_at);
CREATE INDEX idx_outcome_events_org_type_occurred ON outcome_events (organization_id, outcome_type, occurred_at);
CREATE INDEX idx_outcome_events_org_channel ON outcome_events (organization_id, channel);

COMMENT ON TABLE outcome_events IS
    'Analytics-facing record of a trusted domain transition (a lead captured, an appointment booked, a human handoff executed, ...). Never the authoritative record of that domain action itself -- Lead/Appointment/VoiceSession/etc. remain authoritative; this table exists purely so Outcome Analytics has one provider/channel-neutral place to aggregate business outcomes from.';

CREATE TABLE organization_outcome_value_config (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL,
    currency VARCHAR(10) NOT NULL DEFAULT 'USD',
    estimated_value_per_lead NUMERIC(12, 2),
    estimated_value_per_appointment NUMERIC(12, 2),
    estimated_value_per_conversion NUMERIC(12, 2),
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_organization_outcome_value_config_organization UNIQUE (organization_id)
);

COMMENT ON TABLE organization_outcome_value_config IS
    'Optional, explicitly customer-configured estimated business value per outcome (see the phase''s own "estimated value influenced, never actual revenue" requirement). A NULL field means no estimate is configured -- the analytics API must never fabricate a default dollar value.';

-- Read-only for every role including VIEWER: Outcome Analytics has no write endpoint of its own
-- in V1 beyond the organization-wide business-value configuration, which reuses the EXISTING
-- ORGANIZATION_MANAGE permission (see AnalyticsController) rather than inventing a second
-- management permission for a single small config write (see the phase's own "do not create
-- unnecessary management permissions" guidance).
INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'ANALYTICS_VIEW', 'View outcome analytics, funnels, and business-impact metrics', now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER')
  AND p.code = 'ANALYTICS_VIEW';
