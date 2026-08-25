-- WhatsApp Channel Integration. Adds channel awareness to the existing conversation model
-- (never a second conversation table -- see the phase's own explicit "reuse the existing
-- conversation model" requirement) plus two new, WhatsApp-specific tables: one organization-
-- scoped connection row per organization, and an inbound-message idempotency ledger so a
-- retried Meta webhook delivery can never be processed twice.

-- channel defaults to 'WEB' both at the DB level and in Conversation's Java field, so every
-- existing call site (ChatService.createConversation, PublicWidgetService's conversation
-- creation) needs no code change to keep producing WEB conversations exactly as before.
ALTER TABLE conversations ADD COLUMN channel VARCHAR(30) NOT NULL DEFAULT 'WEB';

-- Supports WhatsAppChannelRouter/WhatsAppChatService's find-or-create-conversation-by-phone
-- lookup (agentId, channel, visitorId) -- not a unique constraint: a conversation is a mutable,
-- application-managed concept (see V8), and the lookup query picks the most recently created
-- match rather than relying on the database to enforce at-most-one.
CREATE INDEX idx_conversations_agent_channel_visitor ON conversations (agent_id, channel, visitor_id);

-- One organization's connection to Meta's WhatsApp Cloud API. At most one row per
-- organization_id (reconnecting updates this row rather than creating a second, ambiguous one --
-- same convention as calendar_connections/crm_connections). phone_number_id is GLOBALLY unique
-- (not just per-organization): it is Meta's own routing key, and it must resolve to exactly one
-- tenant -- this uniqueness constraint is the actual security boundary that makes
-- ChannelAgentRouter's phoneNumberId -> organizationId lookup trustworthy.
CREATE TABLE whatsapp_connections (
    id                       UUID PRIMARY KEY,
    organization_id          UUID NOT NULL,
    provider                 VARCHAR(30) NOT NULL,
    business_account_id      VARCHAR(255),
    phone_number_id          VARCHAR(255),
    display_phone_number     VARCHAR(50),
    external_business_name   VARCHAR(255),
    encrypted_access_token   TEXT,
    default_agent_id         UUID,
    status                   VARCHAR(30) NOT NULL,
    version                  BIGINT NOT NULL DEFAULT 0,
    created_at               TIMESTAMP NOT NULL,
    updated_at               TIMESTAMP NOT NULL,
    CONSTRAINT uq_whatsapp_connections_organization UNIQUE (organization_id),
    CONSTRAINT uq_whatsapp_connections_phone_number_id UNIQUE (phone_number_id),
    CONSTRAINT fk_whatsapp_connections_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    -- SET NULL (not CASCADE, not NO ACTION): deleting the assigned default agent must not
    -- destroy the WhatsApp connection itself -- it simply becomes unassigned, matching this
    -- phase's "downgrade/removal never destroys other configuration" principle. default_agent_id
    -- is validated same-organization at the application layer (WhatsAppConnectionService), not
    -- by a DB-level composite FK -- same precedent as every other cross-entity reference in this
    -- schema.
    CONSTRAINT fk_whatsapp_connections_default_agent FOREIGN KEY (default_agent_id)
        REFERENCES agents (id) ON DELETE SET NULL
);
-- phone_number_id/organization_id are nullable-but-unique: a connection can briefly exist with
-- status ERROR/DISCONNECTED and cleared credentials (mirroring
-- HubSpotOAuthService#disconnect's identical "clear tokens, keep the row" pattern) without ever
-- holding two NULLs foul of the unique constraint -- Postgres treats multiple NULLs in a unique
-- column as distinct, so this is safe.

CREATE INDEX idx_whatsapp_connections_organization_id ON whatsapp_connections (organization_id);

-- Idempotency ledger for inbound Meta webhook message deliveries. Meta may redeliver the same
-- message/event after a timeout or non-2xx response; provider_message_id is the one thing that
-- makes a redelivery detectable, and the UNIQUE constraint (not solely an in-memory cache) is
-- what the phase's spec explicitly requires -- a duplicate provider message id must never
-- trigger a second LLM call, lead, appointment, email, or CRM write. Rows are never updated;
-- WhatsAppWebhookService's INSERT ... ON CONFLICT DO NOTHING is the entire enforcement
-- mechanism (see BillingService's identical native-upsert precedent from the Billing phase for
-- why this must be a real atomic statement, not read-then-insert).
CREATE TABLE whatsapp_inbound_events (
    id                  UUID PRIMARY KEY,
    provider_message_id VARCHAR(255) NOT NULL,
    organization_id     UUID,
    phone_number_id     VARCHAR(255),
    received_at         TIMESTAMP NOT NULL,
    created_at          TIMESTAMP NOT NULL,
    CONSTRAINT uq_whatsapp_inbound_events_provider_message_id UNIQUE (provider_message_id)
);
-- organization_id is nullable: a message can arrive for a phone_number_id this platform does
-- not (or no longer) recognise -- the row is still recorded for idempotency/observability
-- purposes even though no tenant could be resolved.
