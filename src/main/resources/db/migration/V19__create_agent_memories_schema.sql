-- Memory + Context Management phase: durable, structured facts about a customer that stay
-- useful across future conversations -- a separate concern from conversation history (see
-- ConversationMessage, unchanged). Memory is written exclusively through the tool-calling
-- framework (save_memory/forget_memory tools, see AgentRuntime) so it reuses that framework's
-- existing per-agent enablement, policy engine, and audit posture rather than introducing a
-- second, parallel extraction pipeline.
--
-- RBAC: reuses the existing AGENT_VIEW/AGENT_MANAGE permissions (V2) -- viewing/deleting stored
-- memory for an agent is "agent activity data," the same class of operation Lead/Appointment
-- visibility already is. No new permission codes are introduced.

CREATE TABLE agent_memories (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    agent_id        UUID NOT NULL,
    subject_type    VARCHAR(30) NOT NULL,
    subject_id      VARCHAR(255) NOT NULL,
    memory_type     VARCHAR(30) NOT NULL,
    key             VARCHAR(100) NOT NULL,
    value           VARCHAR(1000) NOT NULL,
    source          VARCHAR(30) NOT NULL,
    confidence      VARCHAR(20) NOT NULL,
    version         BIGINT NOT NULL DEFAULT 0,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_agent_memories_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_agent_memories_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE,
    -- The real, race-free guard behind MemoryService's check-then-upsert (see its Javadoc,
    -- mirroring LeadService's established (organization_id, email)/(organization_id, phone)
    -- pattern): a concurrent save_memory call racing to CREATE the same (agent, subject, type,
    -- key) for the first time fails this constraint and is retried as an update, never
    -- duplicated.
    CONSTRAINT uq_agent_memories_subject_key UNIQUE (agent_id, subject_type, subject_id, memory_type, key)
);

-- Lookups are always scoped to (agent_id, subject_type, subject_id) -- the constraint's own
-- leftmost columns already cover this, so no separate index is added (same reasoning as
-- agent_tools' unique constraint in V16).
CREATE INDEX idx_agent_memories_organization_id ON agent_memories (organization_id);

-- Resume checkpoint for a paused (REQUIRE_APPROVAL) tool call -- additive column on the existing
-- approval_requests table (V17), mirroring its own knowledge_context column exactly: memory
-- context is recomputed fresh at the moment of actual tool execution just like knowledge
-- context already is, this column only carries the value across the pause/resume boundary.
ALTER TABLE approval_requests ADD COLUMN memory_context TEXT;
