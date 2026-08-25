-- Business Tools + Per-Agent Tool Enablement phase: (1) which platform tools each agent has
-- enabled/configured, (2) the minimal Lead domain for AI-driven lead capture, and (3) the
-- minimal Appointment domain for internal-only availability/booking.
--
-- RBAC: reuses the existing AGENT_VIEW/AGENT_MANAGE permissions (V2) for all of this -- tool
-- enablement, lead visibility, and appointment data are all "agent configuration/agent activity"
-- in the same sense agent CRUD already is. No new permission codes are introduced.

CREATE TABLE agent_tools (
    id                  UUID PRIMARY KEY,
    agent_id            UUID NOT NULL,
    tool_name           VARCHAR(150) NOT NULL,
    enabled             BOOLEAN NOT NULL,
    configuration_json  TEXT,
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMP NOT NULL,
    updated_at          TIMESTAMP NOT NULL,
    CONSTRAINT fk_agent_tools_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE,
    CONSTRAINT uq_agent_tools_agent_tool_name UNIQUE (agent_id, tool_name)
);
-- tool_name is a plain string, never a foreign key: the set of real tools is the application's
-- own ToolRegistry (Spring-managed beans), not a database table -- see AgentToolService, the one
-- place that validates a tool_name against the live registry before a row referencing it is ever
-- written. The unique constraint's leftmost column (agent_id) already serves lookups by agent, so
-- no separate single-column index is added, matching agent_knowledge_bases' precedent (V14).

CREATE TABLE leads (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    agent_id        UUID NOT NULL,
    conversation_id UUID NOT NULL,
    name            VARCHAR(200) NOT NULL,
    email           VARCHAR(255),
    phone           VARCHAR(50),
    company         VARCHAR(200),
    requirement     VARCHAR(2000),
    source          VARCHAR(100),
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_leads_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_leads_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);
-- CASCADE matches agents/knowledge_bases: a lead has no standalone value once its organization is
-- hard-deleted. No FK to conversations: conversations are not otherwise ever deleted in this
-- application, so this is future-proofing only, not a currently-exercised path.

CREATE INDEX idx_leads_organization_id_created_at ON leads (organization_id, created_at);
CREATE INDEX idx_leads_organization_id_agent_id ON leads (organization_id, agent_id);
-- Partial unique indexes back LeadService's check-then-upsert duplicate handling: a second lead
-- capture for the same organization + email (or + phone, when no email was given) updates the
-- existing row instead of creating a duplicate. Partial (WHERE ... IS NOT NULL) because a lead
-- legitimately may have neither, either, or both contact methods -- NULL must never be treated as
-- a value two leads "collide" on.
CREATE UNIQUE INDEX uq_leads_org_email ON leads (organization_id, lower(email)) WHERE email IS NOT NULL;
CREATE UNIQUE INDEX uq_leads_org_phone ON leads (organization_id, phone) WHERE phone IS NOT NULL;

-- btree_gist is required for the EXCLUDE constraint below (an equality exclusion over agent_id
-- combined with a range-overlap exclusion over the appointment's time range) -- a standard
-- bundled Postgres contrib extension, available wherever pgvector (V14) already is.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE appointments (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    agent_id        UUID NOT NULL,
    conversation_id UUID NOT NULL,
    customer_name   VARCHAR(200) NOT NULL,
    customer_email  VARCHAR(255),
    customer_phone  VARCHAR(50),
    start_time      TIMESTAMPTZ NOT NULL,
    end_time        TIMESTAMPTZ NOT NULL,
    timezone        VARCHAR(60) NOT NULL,
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_appointments_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_appointments_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE,
    CONSTRAINT chk_appointments_time_order CHECK (end_time > start_time),
    -- The actual, race-free overlap guard (see InternalBookingProvider's Javadoc): no two BOOKED
    -- appointments for the same agent may have overlapping [start_time, end_time) ranges. CANCELLED
    -- appointments are excluded from this constraint entirely so cancelling and re-booking the same
    -- slot is always possible.
    CONSTRAINT excl_appointments_no_overlap EXCLUDE USING gist (
        agent_id WITH =,
        tstzrange(start_time, end_time) WITH &&
    ) WHERE (status = 'BOOKED')
);

CREATE INDEX idx_appointments_organization_id ON appointments (organization_id);
CREATE INDEX idx_appointments_agent_id_start_time ON appointments (agent_id, start_time);
