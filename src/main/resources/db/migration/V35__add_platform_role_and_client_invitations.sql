-- Phase R1.1: the platform-level ADMIN/CLIENT distinction, replacing ORGANIZATION_MANAGE as the
-- authority for which UI a user receives (see PlatformRole's Javadoc). Every existing row
-- (including every existing organization OWNER) defaults to CLIENT -- the only user who should
-- become ADMIN is the platform operator, promoted separately via the documented bootstrap
-- mechanism (see README's "Admin bootstrap" section), never by this migration guessing who that
-- is from existing data.
ALTER TABLE users ADD COLUMN platform_role VARCHAR(20) NOT NULL DEFAULT 'CLIENT';

-- A pending invitation for a business (organization) to be onboarded as a CLIENT. Mirrors
-- password_reset_tokens' exact security shape (only a SHA-256 hash of the raw token is ever
-- stored, one-time use via consumed_at) -- see ClientInvitation's Javadoc.
CREATE TABLE client_invitations (
    id                  UUID PRIMARY KEY,
    email               VARCHAR(255) NOT NULL,
    organization_id     UUID NOT NULL,
    role_id             UUID NOT NULL,
    invited_by_user_id  UUID NOT NULL,
    token_hash          VARCHAR(255) NOT NULL,
    expires_at          TIMESTAMP NOT NULL,
    consumed_at         TIMESTAMP,
    canceled_at         TIMESTAMP,
    created_at          TIMESTAMP NOT NULL,
    CONSTRAINT uq_client_invitations_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_client_invitations_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_client_invitations_role FOREIGN KEY (role_id)
        REFERENCES roles (id),
    CONSTRAINT fk_client_invitations_invited_by FOREIGN KEY (invited_by_user_id)
        REFERENCES users (id)
);
-- fk_client_invitations_role intentionally has no ON DELETE action, matching every other
-- role_id foreign key in this schema (organization_members, client_invitations): a role still
-- referenced by a pending invitation must not be silently deletable.

CREATE INDEX idx_client_invitations_email ON client_invitations (email);
CREATE INDEX idx_client_invitations_organization_id ON client_invitations (organization_id);
