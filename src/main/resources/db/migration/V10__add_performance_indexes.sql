-- Production Hardening Phase 7: closes two indexing gaps identified during the architecture
-- review, using the same leftmost-prefix-coverage convention already documented and applied
-- consistently everywhere else in this schema (V1, V3, V6, V7).

-- conversations never got the (organization_id, created_at) composite that every other
-- "filter by parent + order/filter by time" table in this schema has (llm_usage_records in V7,
-- and conversation_messages in this SAME V8 migration file) -- an inconsistency introduced
-- within V8 itself. ConversationRepository.search always filters by organization_id and always
-- orders by created_at desc; without this composite, that query can use the org_id index to
-- narrow rows but must then perform a separate sort step rather than walking an index that
-- already delivers rows in the required order.
CREATE INDEX idx_conversations_organization_id_created_at ON conversations (organization_id, created_at);

-- Now redundant: the composite index above already covers organization_id-only lookups via its
-- leftmost column, exactly like organization_members.organization_id (documented in V1/V3) and
-- llm_usage_records.organization_id (documented in V7) -- a same-shape composite always
-- subsumes a single-column index on its own leftmost column for a B-tree index, so this is safe
-- to drop without any query losing index support.
DROP INDEX idx_conversations_organization_id;

-- AgentStatsService's per-agent stats endpoint (GET .../agents/{agentId}/stats) backs its
-- "active conversations" and "successful/failed requests" counts with
-- ConversationRepository.countByAgentIdAndStatus and
-- LlmUsageRecordRepository.countByAgentIdAndStatus -- both filter on exactly this (agent_id,
-- status) pair, but each table previously only had a single-column agent_id index to work with,
-- meaning Postgres narrows to one agent's rows via that index and then has to scan all of them
-- to apply the status filter. The existing single-column agent_id indexes are left in place
-- (still needed by other agent_id-only queries such as findByAgentId/sumTotalTokensByAgentId) --
-- only the new composites are added here.
CREATE INDEX idx_conversations_agent_id_status ON conversations (agent_id, status);
CREATE INDEX idx_llm_usage_records_agent_id_status ON llm_usage_records (agent_id, status);
