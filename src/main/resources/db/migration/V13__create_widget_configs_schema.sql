-- Embeddable AI Chatbot Widget Phase: one widget configuration per agent, publicly reachable
-- via its own random `public_id` (never the agent's own id/organization id -- see
-- widget.WidgetConfig's Javadoc for why this is a second, independently rotatable identifier).

CREATE TABLE widget_configs (
    id                UUID PRIMARY KEY,
    agent_id          UUID NOT NULL,
    public_id         UUID NOT NULL,
    enabled           BOOLEAN NOT NULL DEFAULT false,
    title             VARCHAR(150) NOT NULL DEFAULT 'Chat with us',
    welcome_message   VARCHAR(500),
    launcher_position VARCHAR(20) NOT NULL DEFAULT 'BOTTOM_RIGHT',
    theme_color       VARCHAR(7) NOT NULL DEFAULT '#4F46E5',
    placeholder_text  VARCHAR(200) NOT NULL DEFAULT 'Type a message...',
    avatar_url        VARCHAR(500),
    allowed_origins   TEXT,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    CONSTRAINT fk_widget_configs_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE,
    -- Exactly one widget configuration per agent -- the admin API upserts this single row
    -- rather than ever creating a second one (see WidgetService).
    CONSTRAINT uq_widget_configs_agent_id UNIQUE (agent_id),
    -- Enforces public_id uniqueness at the database level, not just application logic; Postgres
    -- also auto-creates a unique index backing this constraint, so a separate CREATE INDEX for
    -- the public-lookup path is redundant (same reasoning as every other UNIQUE column in this
    -- schema, e.g. users.email in V4).
    CONSTRAINT uq_widget_configs_public_id UNIQUE (public_id)
);
-- allowed_origins is a nullable, comma-separated list of "scheme://host[:port]" origins,
-- enforced at the application layer (PublicWidgetService), not via a CHECK constraint --
-- validating URL syntax in SQL would duplicate the same logic SecurityConfig already has for
-- app.cors.allowed-origins. NULL/blank means unrestricted (the default): a first-time widget
-- setup must not require configuring this to work at all.
