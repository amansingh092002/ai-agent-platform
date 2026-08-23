-- Bridges the new UUID-keyed auth.users identity to the pre-existing BIGINT-keyed
-- organization_members.user_id / audit_logs.user_id columns, WITHOUT touching either of
-- those already-applied tables (V1) or their FK-less-by-design user_id columns.
--
-- organization_members.user_id was deliberately designed to hold an external, BIGINT
-- identity representation with no foreign key (see V1's comments). Now that authentication
-- lives in-process with UUID primary keys, this column adds exactly that external BIGINT
-- representation for our own users: every user automatically receives a stable, unique,
-- database-generated BIGINT value that the organization/membership APIs use to populate
-- organization_members.user_id -- still no FK, preserving the existing architecture exactly,
-- just giving the application a reliable way to bridge UUID auth identity to it.
ALTER TABLE users
    ADD COLUMN numeric_id BIGINT GENERATED ALWAYS AS IDENTITY;

ALTER TABLE users
    ADD CONSTRAINT uq_users_numeric_id UNIQUE (numeric_id);
