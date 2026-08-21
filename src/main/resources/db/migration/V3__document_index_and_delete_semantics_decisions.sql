-- Documents two intentional V1 design decisions as catalog comments. This is deliberately
-- an additive, no-op migration: COMMENT ON changes no table structure, constraint, or row,
-- so it is safe to run after V1/V2 are already applied elsewhere -- it cannot conflict with
-- their already-recorded checksums. The comments are then discoverable at runtime (e.g. via
-- `\d+ organization_members` in psql, or pg_catalog.obj_description), not just by reading
-- migration source history.

COMMENT ON CONSTRAINT uq_organization_members_org_user ON organization_members IS
    'Intentionally the only index covering organization_members.organization_id lookups. organization_id is the leftmost column of this UNIQUE(organization_id, user_id) btree, and Postgres can use any leftmost prefix of a multi-column btree index for equality/range lookups on that prefix alone, so a separate single-column index on organization_id would be redundant write overhead with no query-plan benefit.';

COMMENT ON CONSTRAINT fk_organization_members_role ON organization_members IS
    'Intentionally has no ON DELETE action (NO ACTION/RESTRICT, the Postgres default): a role that is currently assigned to at least one organization member must not be silently deletable. Callers must reassign or remove the referencing membership(s) before the role itself can be deleted.';
