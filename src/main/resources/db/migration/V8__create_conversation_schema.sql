-- Conversation persistence + chat completion backend. A conversation belongs to exactly one
-- organization and one agent (both denormalized onto the conversation row -- not just derived
-- via agent_id -- specifically so callers can defensively verify
-- conversation.organization_id == agent.organization_id without an extra join, per the
-- required tenant-isolation checks).
--
-- No public_id / separate public identifier was introduced for agents: Agent.id is already a
-- cryptographically random (GenerationType.UUID) value with no sequential/guessable structure
-- and never encodes organization_id or any other internal detail, so it is already safe to
-- expose in website embed code. A separate rotatable public identifier would only add value if
-- credential-style rotation (revoke a leaked embed ID without recreating the agent) becomes a
-- real requirement -- reasonable future work, not needed for this phase.

CREATE TABLE conversations (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    agent_id        UUID NOT NULL,
    visitor_id      VARCHAR(100) NOT NULL,
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_conversations_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_conversations_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE
);
-- CASCADE (not SET NULL): unlike llm_usage_records/audit_logs, a conversation has no
-- standalone billing/audit value once its agent is gone -- it is operational content, matching
-- organization_members/roles/agents, not the "must survive deletion" precedent.
-- visitor_id is a server-generated opaque token (see ChatService) -- never a SaaS user id,
-- since website visitors are anonymous by design (see V1's organization_members.user_id
-- comment for the analogous reasoning about external, non-platform identities).

CREATE INDEX idx_conversations_agent_id ON conversations (agent_id);
CREATE INDEX idx_conversations_organization_id ON conversations (organization_id);

CREATE TABLE conversation_messages (
    id              UUID PRIMARY KEY,
    conversation_id UUID NOT NULL,
    role            VARCHAR(20) NOT NULL,
    content         TEXT NOT NULL,
    token_count     INTEGER NULL,
    sequence_number BIGINT GENERATED ALWAYS AS IDENTITY,
    created_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_conversation_messages_conversation FOREIGN KEY (conversation_id)
        REFERENCES conversations (id) ON DELETE CASCADE
);
-- sequence_number is a globally monotonic, DB-generated tiebreaker (same technique as
-- users.numeric_id in V5): two messages from the same turn (user then assistant) can be
-- persisted within the same millisecond, and Postgres TIMESTAMP resolution alone is not a
-- reliable deterministic ordering guarantee. Ordering by sequence_number is used instead of
-- created_at for all "messages in order" queries; created_at remains for display/audit and
-- because it is the specific index the application needs (below).
--
-- Does NOT duplicate the agent's system_prompt into every message: the system prompt lives
-- once on Agent and is read from there when building each completion request.
-- token_count is populated only for ASSISTANT messages (= the provider's reported
-- output_tokens for that turn); providers do not report a meaningful per-message token cost
-- for individual historical USER messages, so that column stays NULL for those rows.

CREATE INDEX idx_conversation_messages_conversation_id_created_at ON conversation_messages (conversation_id, created_at);
-- No separate single-column index on conversation_id alone: this composite index already
-- covers that lookup as its leftmost column (same reasoning as
-- organization_members.organization_id in V1/V6's documentation), so a redundant index would
-- add write overhead with no query-plan benefit.
