-- Production Hardening Phase 2: optimistic locking for organization_llm_quotas.
--
-- Without a version column, two concurrent PATCH /organizations/{id}/quota admin edits
-- silently lost-update each other (last write wins, no conflict detection). Hibernate's
-- @Version support increments and checks this column automatically on every UPDATE; a
-- mismatch throws an optimistic-locking failure, which GlobalExceptionHandler maps to 409.
--
-- DEFAULT 0 backfills existing rows safely; the application always relies on Hibernate to
-- manage this column going forward, never setting it directly (same convention as every other
-- DEFAULT added purely for a safe ALTER in this schema's history).
ALTER TABLE organization_llm_quotas
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
