-- Phase M: Guardrails + Policy Expansion. Adds ONE organization-level and ONE agent-level
-- guardrail configuration table -- see OrganizationGuardrailPolicy/AgentGuardrailPolicy's
-- Javadoc. Both are lazily provisioned (a row is created only on first write, mirroring
-- OrganizationBilling's established pattern); an organization/agent with no row is governed
-- purely by platform defaults (app.guardrails.* in application.yaml). Purely additive: no
-- existing table (V1-V25) is altered.

CREATE TABLE organization_guardrail_policies (
    id                             UUID PRIMARY KEY,
    organization_id                UUID NOT NULL,
    blocked_topics_json            TEXT,
    escalation_topics_json         TEXT,
    pii_action                     VARCHAR(20),
    forbidden_output_phrases_json  TEXT,
    required_disclaimer            VARCHAR(500),
    max_response_length            INTEGER,
    max_email_recipients           INTEGER,
    blocked_email_domains_json     TEXT,
    transfer_to_human_enabled      BOOLEAN,
    business_hours_enabled         BOOLEAN,
    business_hours_start           VARCHAR(5),
    business_hours_end             VARCHAR(5),
    business_hours_timezone        VARCHAR(60),
    require_approval_for_all_tools BOOLEAN,
    prompt_injection_action        VARCHAR(20),
    version                        BIGINT NOT NULL DEFAULT 0,
    created_at                     TIMESTAMP NOT NULL,
    updated_at                     TIMESTAMP NOT NULL,
    CONSTRAINT uq_organization_guardrail_policies_organization UNIQUE (organization_id),
    CONSTRAINT fk_organization_guardrail_policies_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE
);

CREATE TABLE agent_guardrail_policies (
    id                             UUID PRIMARY KEY,
    agent_id                       UUID NOT NULL,
    blocked_topics_json            TEXT,
    escalation_topics_json         TEXT,
    pii_action                     VARCHAR(20),
    max_response_length            INTEGER,
    require_approval_for_all_tools BOOLEAN,
    transfer_to_human_enabled      BOOLEAN,
    version                        BIGINT NOT NULL DEFAULT 0,
    created_at                     TIMESTAMP NOT NULL,
    updated_at                     TIMESTAMP NOT NULL,
    CONSTRAINT uq_agent_guardrail_policies_agent UNIQUE (agent_id),
    CONSTRAINT fk_agent_guardrail_policies_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);

-- RBAC: viewing vs. managing guardrail configuration is a meaningfully different authority than
-- plain agent/organization management (a member could otherwise silently weaken safety
-- guardrails) -- matching APPROVAL_MANAGE/EVALUATION_MANAGE's existing precedent (V17, V25).
INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'GUARDRAIL_VIEW',   'View guardrail/policy configuration', now(), now()),
    (gen_random_uuid(), 'GUARDRAIL_MANAGE', 'Create and update guardrail/policy configuration', now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN')
  AND p.code IN ('GUARDRAIL_VIEW', 'GUARDRAIL_MANAGE');

-- MEMBER/VIEWER: read-only -- guardrail configuration controls safety-critical behavior and is
-- deliberately NOT editable by MEMBER (unlike AGENT_MANAGE), matching the phase's own "guardrail
-- configuration is sensitive" requirement.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('MEMBER', 'VIEWER')
  AND p.code = 'GUARDRAIL_VIEW';
