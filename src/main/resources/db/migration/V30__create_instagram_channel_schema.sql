-- Phase P: Instagram Channel + Social Lead Automation. Adds Instagram awareness to the EXISTING
-- conversation model (never a second conversation table) plus two new, Instagram-specific
-- tables: one organization-scoped connection row per organization, and an inbound-event
-- idempotency ledger so a retried Meta webhook delivery can never be processed twice. Mirrors
-- V22's WhatsApp schema structurally; foreign keys included from the start this time (see the
-- V29 follow-up that had to add them retroactively for Phase O's tables).

-- Supports InstagramChannelAgentRouter/InstagramChatService's find-or-create-conversation-by-
-- sender lookup (agentId, channel, visitorId) -- same non-unique index shape as V22's WhatsApp
-- equivalent (a conversation is a mutable, application-managed concept, see V8).
CREATE INDEX idx_conversations_agent_channel_visitor_instagram ON conversations (agent_id, channel, visitor_id) WHERE channel = 'INSTAGRAM';

-- One organization's connection to an Instagram professional account via Meta's Instagram
-- Messaging API. At most one row per organization_id (reconnecting updates this row rather than
-- creating a second, ambiguous one -- same convention as whatsapp_connections/calendar_connections/
-- crm_connections). instagram_business_account_id is GLOBALLY unique: it is Meta's own routing
-- key (the webhook's messaging recipient id), and this uniqueness constraint is the actual
-- security boundary that makes InstagramChannelAgentRouter's lookup trustworthy -- one Instagram
-- identity can never be attached to more than one organization.
CREATE TABLE instagram_connections (
    id                              UUID PRIMARY KEY,
    organization_id                 UUID NOT NULL,
    instagram_business_account_id   VARCHAR(255),
    username                        VARCHAR(255),
    display_name                    VARCHAR(255),
    encrypted_access_token          TEXT,
    default_agent_id                UUID,
    status                          VARCHAR(30) NOT NULL,
    version                         BIGINT NOT NULL DEFAULT 0,
    created_at                      TIMESTAMP NOT NULL,
    updated_at                      TIMESTAMP NOT NULL,
    CONSTRAINT uq_instagram_connections_organization UNIQUE (organization_id),
    CONSTRAINT uq_instagram_connections_business_account_id UNIQUE (instagram_business_account_id),
    CONSTRAINT fk_instagram_connections_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    -- SET NULL, not CASCADE: deleting the assigned default agent must not destroy the Instagram
    -- connection itself -- it simply becomes unassigned (same precedent as
    -- fk_whatsapp_connections_default_agent). default_agent_id is validated same-organization at
    -- the application layer (InstagramConnectionService), not by a DB-level composite FK.
    CONSTRAINT fk_instagram_connections_default_agent FOREIGN KEY (default_agent_id)
        REFERENCES agents (id) ON DELETE SET NULL
);
-- instagram_business_account_id is nullable-but-unique: a connection can briefly exist with
-- status ERROR/DISCONNECTED and cleared credentials without ever holding two NULLs foul of the
-- unique constraint -- Postgres treats multiple NULLs in a unique column as distinct.

CREATE INDEX idx_instagram_connections_organization_id ON instagram_connections (organization_id);

-- Idempotency ledger for inbound Meta Instagram webhook message deliveries -- identical
-- reasoning to whatsapp_inbound_events (V22): provider_message_id's UNIQUE constraint is the
-- entire enforcement mechanism (a real, atomic INSERT ... ON CONFLICT DO NOTHING), never a
-- Java-level check-then-insert and never solely an in-memory cache.
CREATE TABLE instagram_inbound_events (
    id                              UUID PRIMARY KEY,
    provider_message_id             VARCHAR(255) NOT NULL,
    organization_id                 UUID,
    instagram_business_account_id   VARCHAR(255),
    received_at                     TIMESTAMP NOT NULL,
    created_at                      TIMESTAMP NOT NULL,
    CONSTRAINT uq_instagram_inbound_events_provider_message_id UNIQUE (provider_message_id)
);
-- organization_id is nullable: a message can arrive for an instagram_business_account_id this
-- platform does not (or no longer) recognise -- the row is still recorded for idempotency/
-- observability purposes even though no tenant could be resolved.
