-- Foundation schema for the multi-tenant AI Agent SaaS platform.
-- Establishes organizations, organization membership, RBAC (roles/permissions),
-- and audit logging. User identity itself is owned by a separate Auth Service,
-- so user_id columns below are plain BIGINT values with no foreign key.

CREATE TABLE organizations (
    id          UUID PRIMARY KEY,
    name        VARCHAR(150) NOT NULL,
    slug        VARCHAR(100) NOT NULL,
    status      VARCHAR(30)  NOT NULL,
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL,
    CONSTRAINT uq_organizations_slug UNIQUE (slug)
);

CREATE TABLE roles (
    id              UUID PRIMARY KEY,
    organization_id UUID NULL,
    name            VARCHAR(100) NOT NULL,
    description     VARCHAR(255),
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_roles_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE
);

-- System roles (organization_id IS NULL) must have unique names.
-- Organization-specific roles must have unique names within their own organization.
-- A single non-partial UNIQUE(organization_id, name) would not work here because
-- Postgres treats NULLs as distinct, so it would never catch duplicate system role names.
CREATE UNIQUE INDEX uq_roles_system_name ON roles (name) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX uq_roles_org_name ON roles (organization_id, name) WHERE organization_id IS NOT NULL;
CREATE INDEX idx_roles_organization_id ON roles (organization_id);

CREATE TABLE permissions (
    id          UUID PRIMARY KEY,
    code        VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    created_at  TIMESTAMP NOT NULL,
    updated_at  TIMESTAMP NOT NULL,
    CONSTRAINT uq_permissions_code UNIQUE (code)
);

CREATE TABLE role_permissions (
    role_id       UUID NOT NULL,
    permission_id UUID NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id)
        REFERENCES roles (id) ON DELETE CASCADE,
    CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id)
        REFERENCES permissions (id) ON DELETE CASCADE
);

CREATE TABLE organization_members (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    user_id         BIGINT NOT NULL,
    role_id         UUID NOT NULL,
    status          VARCHAR(30) NOT NULL,
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_organization_members_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_organization_members_role FOREIGN KEY (role_id)
        REFERENCES roles (id),
    CONSTRAINT uq_organization_members_org_user UNIQUE (organization_id, user_id)
);
-- user_id intentionally has NO foreign key: the Auth Service owns user identity
-- in a separate database, and cross-database foreign keys are not possible/desired.

-- (organization_id, user_id) above already indexes organization_id as its leftmost
-- column, so a separate single-column index on organization_id would be redundant.
CREATE INDEX idx_organization_members_user_id ON organization_members (user_id);

CREATE TABLE audit_logs (
    id              UUID PRIMARY KEY,
    organization_id UUID NULL,
    user_id         BIGINT NULL,
    action          VARCHAR(100) NOT NULL,
    resource_type   VARCHAR(100),
    resource_id     UUID,
    metadata        JSONB,
    created_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_audit_logs_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE SET NULL
);
-- user_id intentionally has NO foreign key, for the same reason as organization_members.user_id.
-- organization_id uses ON DELETE SET NULL (not CASCADE): audit records must never be
-- silently destroyed as a side effect of deleting the organization they describe.

CREATE INDEX idx_audit_logs_organization_id ON audit_logs (organization_id);
CREATE INDEX idx_audit_logs_user_id ON audit_logs (user_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at);
