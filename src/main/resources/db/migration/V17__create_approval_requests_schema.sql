-- Human-in-the-Loop Approval + Escalation phase: a tool call paused by ToolPolicyEngine's
-- REQUIRE_APPROVAL decision, waiting for a human decision, plus the minimal checkpoint needed to
-- resume AgentRuntime's paused loop once that decision is made (see ApprovalRequest's Javadoc for
-- why the checkpoint columns live on this same table rather than a separate one).
--
-- RBAC: a new APPROVAL_MANAGE permission is introduced (see below) -- approving/rejecting a
-- real-world, potentially irreversible action (e.g. booking an appointment) is a meaningfully
-- different authority than AGENT_MANAGE/TOOL configuration, so it is not folded into an existing
-- permission. Viewing/listing approvals reuses the existing "any active member can read" pattern
-- (see AgentService/LeadService) and needs no new permission.
CREATE TABLE approval_requests (
    id                          UUID PRIMARY KEY,
    organization_id             UUID NOT NULL,
    agent_id                    UUID NOT NULL,
    conversation_id             UUID NOT NULL,
    tool_name                   VARCHAR(150) NOT NULL,
    tool_call_id                VARCHAR(100) NOT NULL,
    requested_arguments_json    TEXT,
    status                      VARCHAR(30) NOT NULL,
    initiated_by                VARCHAR(50) NOT NULL,
    reviewed_by                 BIGINT,
    reviewed_at                 TIMESTAMP,
    rejection_reason            VARCHAR(1000),
    execution_result_json       TEXT,
    executed_at                 TIMESTAMP,
    expires_at                  TIMESTAMP NOT NULL,
    -- Resume checkpoint for AgentRuntime's paused tool-calling loop -- internal plumbing, not a
    -- domain concept of "approval" itself; see ApprovalRequest's Javadoc.
    working_messages_json       TEXT NOT NULL,
    remaining_tool_calls_json   TEXT NOT NULL,
    knowledge_context           TEXT,
    tool_calls_executed_so_far  INTEGER NOT NULL,
    loop_iteration_so_far       INTEGER NOT NULL,
    version                     BIGINT NOT NULL DEFAULT 0,
    created_at                  TIMESTAMP NOT NULL,
    updated_at                  TIMESTAMP NOT NULL,
    CONSTRAINT fk_approval_requests_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_requests_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);
-- No FK to conversations/users: conversations are never deleted in this application (future-
-- proofing only), and reviewed_by identifies a platform user by numeric id the same loose way
-- LlmUsageRecord/AuditLog already reference users -- an approval record must survive a reviewer's
-- account being later removed from the organization (see the "revoked membership" test), so this
-- is a plain column, not a FK with an ON DELETE action to reason about.

CREATE INDEX idx_approval_requests_organization_id_status ON approval_requests (organization_id, status);
CREATE INDEX idx_approval_requests_organization_id_created_at ON approval_requests (organization_id, created_at);
CREATE INDEX idx_approval_requests_agent_id ON approval_requests (agent_id);
CREATE INDEX idx_approval_requests_conversation_id ON approval_requests (conversation_id);

-- Per-agent tool execution policy override (AUTO_EXECUTE / REQUIRE_APPROVAL / DENY) -- NULL means
-- "use the safe, risk-based default" (see ToolPolicyEngine). Additive column on the existing
-- agent_tools table (V16); no data migration needed since every existing row simply keeps using
-- the default.
ALTER TABLE agent_tools ADD COLUMN policy VARCHAR(30);

INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'APPROVAL_MANAGE', 'Approve or reject tool calls paused for human review', now(), now());

-- OWNER/ADMIN/MEMBER get it, matching AGENT_MANAGE's existing grant pattern (V2); VIEWER does not,
-- matching every other *_MANAGE permission's precedent.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN', 'MEMBER')
  AND p.code = 'APPROVAL_MANAGE';
