-- Authentication schema for the in-monolith auth module. Authentication identity is global
-- and NOT organization-owned: users carries no organization_id, and organization_members
-- remains solely responsible for connecting a user to an organization (in a later phase).
--
-- NOTE: organization_members.user_id and audit_logs.user_id remain BIGINT, unchanged by this
-- migration. They were originally external identifiers owned by a separate legacy Auth
-- Service; that BIGINT/UUID type mismatch against this table's UUID-keyed users.id is a
-- known, deliberate gap left for a future phase (linking user_roles/organization membership
-- to this new identity model requires a real data migration, which is out of scope for
-- introducing authentication itself).

CREATE TABLE users (
    id                  UUID PRIMARY KEY,
    username            VARCHAR(100) NOT NULL,
    email               VARCHAR(255) NOT NULL,
    password_hash       VARCHAR(255) NOT NULL,
    enabled             BOOLEAN NOT NULL DEFAULT true,
    account_non_locked  BOOLEAN NOT NULL DEFAULT true,
    created_at          TIMESTAMP NOT NULL,
    updated_at          TIMESTAMP NOT NULL,
    CONSTRAINT uq_users_username UNIQUE (username),
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE user_roles (
    user_id UUID NOT NULL,
    role_id UUID NOT NULL,
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id)
        REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id)
        REFERENCES roles (id)
);
-- fk_user_roles_role intentionally has no ON DELETE action (NO ACTION/RESTRICT), matching
-- organization_members.role_id: a role assigned to at least one user must not be silently
-- deletable.

CREATE INDEX idx_user_roles_role_id ON user_roles (role_id);

CREATE TABLE refresh_tokens (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL,
    token_hash  VARCHAR(255) NOT NULL,
    expires_at  TIMESTAMP NOT NULL,
    revoked     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMP NOT NULL,
    CONSTRAINT uq_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id)
        REFERENCES users (id) ON DELETE CASCADE
);
-- Only the raw token's SHA-256 hash is ever stored; the raw token itself is returned to the
-- client once and never persisted.

CREATE INDEX idx_refresh_tokens_user_id ON refresh_tokens (user_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);

CREATE TABLE password_reset_tokens (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL,
    token_hash  VARCHAR(255) NOT NULL,
    expires_at  TIMESTAMP NOT NULL,
    used        BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMP NOT NULL,
    CONSTRAINT uq_password_reset_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY (user_id)
        REFERENCES users (id) ON DELETE CASCADE
);
-- Same hash-at-rest treatment as refresh_tokens; `used` enforces one-time consumption.

CREATE INDEX idx_password_reset_tokens_user_id ON password_reset_tokens (user_id);
