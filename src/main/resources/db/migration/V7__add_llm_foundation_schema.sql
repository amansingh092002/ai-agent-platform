-- LLM provider integration foundation: extends agents with provider/token-limit
-- configuration, and introduces the organization-level quota model + usage tracking that
-- MUST gate every future LLM provider call, before any real provider call is wired in.

ALTER TABLE agents
    ADD COLUMN provider   VARCHAR(30) NOT NULL DEFAULT 'ANTHROPIC',
    ADD COLUMN max_tokens INTEGER     NOT NULL DEFAULT 1024;
-- Defaults exist only so this ALTER succeeds against any pre-existing rows; the application
-- layer always requires both fields explicitly on agent creation/update (see
-- CreateAgentRequest/UpdateAgentRequest) -- the DB default is a migration-safety mechanism
-- only, never relied on as an implicit application default.

CREATE TABLE organization_llm_quotas (
    id                     UUID PRIMARY KEY,
    organization_id        UUID NOT NULL,
    monthly_token_limit    BIGINT NOT NULL,
    monthly_request_limit  INTEGER NOT NULL,
    daily_request_limit    INTEGER NULL,
    enabled                BOOLEAN NOT NULL DEFAULT true,
    created_at             TIMESTAMP NOT NULL,
    updated_at             TIMESTAMP NOT NULL,
    CONSTRAINT uq_organization_llm_quotas_organization UNIQUE (organization_id),
    CONSTRAINT fk_organization_llm_quotas_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE
);
-- One quota configuration per organization. No quota row for an organization means no
-- allowance: LlmUsageGuard fails closed (rejects every request) rather than assuming
-- unlimited usage -- this is a deliberate safety default, not an oversight. ON DELETE CASCADE
-- because quota configuration is meaningless without its organization (unlike usage history
-- below, which must survive).

CREATE TABLE llm_usage_records (
    id              UUID PRIMARY KEY,
    organization_id UUID NULL,
    agent_id        UUID NULL,
    provider        VARCHAR(30) NOT NULL,
    model           VARCHAR(100) NOT NULL,
    input_tokens    INTEGER NOT NULL DEFAULT 0,
    output_tokens   INTEGER NOT NULL DEFAULT 0,
    total_tokens    INTEGER NOT NULL DEFAULT 0,
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_llm_usage_records_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE SET NULL,
    CONSTRAINT fk_llm_usage_records_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE SET NULL
);
-- organization_id/agent_id use ON DELETE SET NULL (not CASCADE), matching audit_logs: usage
-- history is billing-adjacent and must survive even a hard deletion of the organization/agent
-- that generated it. Always populated by the application at insert time regardless. Never
-- stores conversation content -- only counts and identifiers.

CREATE INDEX idx_llm_usage_records_organization_id_created_at ON llm_usage_records (organization_id, created_at);
CREATE INDEX idx_llm_usage_records_agent_id ON llm_usage_records (agent_id);
CREATE INDEX idx_llm_usage_records_provider_model ON llm_usage_records (provider, model);
