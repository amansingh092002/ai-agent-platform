-- CRM + Email Integrations phase: (1) a single external CRM connection per organization
-- (encrypted OAuth tokens), mirroring calendar_connections (V18) exactly, and (2) a local-lead
-- -> external-CRM-object mapping so re-syncing the same lead updates the existing external record
-- instead of creating a duplicate. No schema change was needed for OAuth state -- oauth_states
-- (V18) was already provider-agnostic (see OAuthState's Javadoc) and is reused as-is for HubSpot.
--
-- RBAC: reuses the existing ORGANIZATION_MANAGE permission (V2, granted OWNER+ADMIN only) for
-- every CRM connect/disconnect mutation, exactly like Google Calendar's own connection endpoints.
-- No new permission codes are introduced.

CREATE TABLE crm_connections (
    id                      UUID PRIMARY KEY,
    organization_id         UUID NOT NULL,
    provider                VARCHAR(30) NOT NULL,
    external_account_id     VARCHAR(255),
    -- Encrypted at the application layer (AES-GCM, see CrmTokenEncryptor/CrmCredentialStore) --
    -- never plaintext at rest, same convention as calendar_connections.
    encrypted_access_token  TEXT,
    encrypted_refresh_token TEXT,
    access_token_expires_at TIMESTAMPTZ,
    scope                   VARCHAR(500),
    status                  VARCHAR(30) NOT NULL,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMP NOT NULL,
    updated_at              TIMESTAMP NOT NULL,
    CONSTRAINT fk_crm_connections_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    -- One connection per organization per provider -- reconnecting the same provider updates the
    -- existing row rather than creating a second, ambiguous connection.
    CONSTRAINT uq_crm_connections_organization_provider UNIQUE (organization_id, provider)
);

CREATE TABLE lead_external_mappings (
    id                      UUID PRIMARY KEY,
    lead_id                 UUID NOT NULL,
    organization_id         UUID NOT NULL,
    provider                VARCHAR(30) NOT NULL,
    external_id             VARCHAR(255),
    status                  VARCHAR(30) NOT NULL,
    last_error              VARCHAR(500),
    last_synced_at          TIMESTAMP,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMP NOT NULL,
    updated_at              TIMESTAMP NOT NULL,
    CONSTRAINT fk_lead_external_mappings_lead FOREIGN KEY (lead_id) REFERENCES leads (id) ON DELETE CASCADE,
    CONSTRAINT fk_lead_external_mappings_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    -- One mapping per (lead, provider) -- re-syncing the same lead always finds and updates this
    -- same row (and, via its external_id, the same external CRM object) rather than creating a
    -- duplicate external record. organization_id is denormalized here (also derivable via the
    -- lead) purely so a tenant-scoped mapping lookup never needs to join through leads.
    CONSTRAINT uq_lead_external_mappings_lead_provider UNIQUE (lead_id, provider)
);

CREATE INDEX idx_lead_external_mappings_organization_id ON lead_external_mappings (organization_id);
