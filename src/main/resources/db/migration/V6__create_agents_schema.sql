-- AI Agent domain: configuration/management only (no LLM calls, conversations, or RAG yet).
-- Every agent belongs to exactly one organization.

CREATE TABLE agents (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    name            VARCHAR(150) NOT NULL,
    description     VARCHAR(1000),
    system_prompt   TEXT NOT NULL,
    model           VARCHAR(100) NOT NULL,
    temperature     DOUBLE PRECISION NOT NULL,
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_agents_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE
);
-- ON DELETE CASCADE matches organization_members/roles: an organization's agents must not
-- survive a hard deletion of that organization. Organization ARCHIVAL is a separate,
-- application-level status change (organizations.status = 'ARCHIVED') that never issues a
-- DELETE statement, so it does not touch this FK and does not remove agents -- archived
-- organizations simply block further agent writes at the application layer.
--
-- `model` is intentionally a free-text identifier (e.g. "claude-sonnet-5", "gpt-4"), not an
-- enum or a provider-specific column: provider/model selection stays fully extensible for a
-- later multi-provider LLM integration phase.

CREATE INDEX idx_agents_organization_id ON agents (organization_id);
CREATE INDEX idx_agents_status ON agents (status);
