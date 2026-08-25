-- Voice Workforce Platform. Voice is a CHANNEL, not a second AI pipeline -- see the phase's own
-- "Channel != Agent != Tool != Workflow" principle. Reuses the existing conversation model
-- exactly like the WhatsApp phase (V22): a voice call's turns are ordinary ConversationMessage
-- rows on a channel-tagged Conversation, never a second message store.

-- One organization's assigned business phone number (provisioned under the platform's own
-- Twilio account -- see TWILIO_ACCOUNT_SID/TWILIO_AUTH_TOKEN in README -- there is no per-
-- organization Twilio credential to store or encrypt, unlike WhatsApp's per-customer Embedded
-- Signup token). phone_number is globally unique: it is the actual routing key
-- VoiceChannelRouter trusts to resolve an inbound call to exactly one tenant.
CREATE TABLE voice_connections (
    id                          UUID PRIMARY KEY,
    organization_id             UUID NOT NULL,
    provider                    VARCHAR(30) NOT NULL,
    phone_number                VARCHAR(30),
    default_agent_id            UUID,
    transfer_phone_number       VARCHAR(30),
    status                      VARCHAR(30) NOT NULL,
    version                     BIGINT NOT NULL DEFAULT 0,
    created_at                  TIMESTAMP NOT NULL,
    updated_at                  TIMESTAMP NOT NULL,
    CONSTRAINT uq_voice_connections_organization UNIQUE (organization_id),
    CONSTRAINT uq_voice_connections_phone_number UNIQUE (phone_number),
    CONSTRAINT fk_voice_connections_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_voice_connections_default_agent FOREIGN KEY (default_agent_id)
        REFERENCES agents (id) ON DELETE SET NULL
);
CREATE INDEX idx_voice_connections_organization_id ON voice_connections (organization_id);

-- Per-agent voice behavior -- mirrors widget_configs' "at most one row per agent" precedent
-- exactly (see WidgetConfig's Javadoc). Never forks the runtime: these values only ever
-- parameterize VoiceChatService/the webhook TwiML builder, never change AgentRuntime itself.
CREATE TABLE agent_voice_configs (
    id                          UUID PRIMARY KEY,
    agent_id                    UUID NOT NULL,
    voice_enabled               BOOLEAN NOT NULL DEFAULT false,
    voice_provider              VARCHAR(30) NOT NULL DEFAULT 'TWILIO',
    voice_id                    VARCHAR(100),
    language                    VARCHAR(20) NOT NULL DEFAULT 'en-US',
    speaking_rate               DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    greeting                    VARCHAR(500),
    interruption_enabled        BOOLEAN NOT NULL DEFAULT true,
    max_call_duration_seconds   INTEGER NOT NULL DEFAULT 600,
    fallback_message            VARCHAR(500),
    business_hours_start        VARCHAR(5),
    business_hours_end          VARCHAR(5),
    business_hours_timezone     VARCHAR(50) NOT NULL DEFAULT 'UTC',
    after_hours_behavior        VARCHAR(30) NOT NULL DEFAULT 'VOICEMAIL_MESSAGE',
    transcript_storage_enabled  BOOLEAN NOT NULL DEFAULT true,
    version                     BIGINT NOT NULL DEFAULT 0,
    created_at                  TIMESTAMP NOT NULL,
    updated_at                  TIMESTAMP NOT NULL,
    CONSTRAINT uq_agent_voice_configs_agent_id UNIQUE (agent_id),
    CONSTRAINT fk_agent_voice_configs_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE
);

-- One phone call, inbound or outbound. external_call_id is the telephony provider's own call
-- id (Twilio CallSid) -- unique so a duplicate status webhook can never create a second row.
CREATE TABLE voice_sessions (
    id                  UUID PRIMARY KEY,
    organization_id     UUID NOT NULL,
    agent_id            UUID NOT NULL,
    provider            VARCHAR(30) NOT NULL,
    external_call_id    VARCHAR(100),
    direction           VARCHAR(20) NOT NULL,
    phone_number        VARCHAR(30) NOT NULL,
    customer_identity   VARCHAR(100),
    status              VARCHAR(30) NOT NULL,
    started_at          TIMESTAMP,
    answered_at         TIMESTAMP,
    ended_at            TIMESTAMP,
    duration_seconds    INTEGER,
    outcome             VARCHAR(500),
    conversation_id     UUID,
    request_id          VARCHAR(100),
    transcript_stored   BOOLEAN NOT NULL DEFAULT true,
    summary             TEXT,
    version             BIGINT NOT NULL DEFAULT 0,
    created_at          TIMESTAMP NOT NULL,
    updated_at          TIMESTAMP NOT NULL,
    CONSTRAINT uq_voice_sessions_external_call_id UNIQUE (external_call_id),
    CONSTRAINT fk_voice_sessions_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_voice_sessions_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE,
    CONSTRAINT fk_voice_sessions_conversation FOREIGN KEY (conversation_id)
        REFERENCES conversations (id) ON DELETE SET NULL
);
-- external_call_id is nullable-but-unique: a row is created the instant we resolve routing,
-- microseconds before we necessarily have Twilio's CallSid in hand in every code path; multiple
-- NULLs are safe under Postgres's unique-index semantics (see the identical WhatsApp precedent).
CREATE INDEX idx_voice_sessions_organization_id ON voice_sessions (organization_id);
CREATE INDEX idx_voice_sessions_organization_direction_created_at ON voice_sessions (organization_id, direction, created_at);

-- The minimal, database-backed outbound call job queue -- see the phase's own explicit
-- "prefer a database-backed job pattern over relying solely on in-memory scheduled tasks"
-- requirement. A lightweight Spring @Scheduled poller reads SCHEDULED rows due now; no Quartz,
-- no separate job platform.
CREATE TABLE outbound_call_schedules (
    id                      UUID PRIMARY KEY,
    organization_id         UUID NOT NULL,
    agent_id                UUID NOT NULL,
    phone_number            VARCHAR(30) NOT NULL,
    customer_identity       VARCHAR(100),
    purpose                 VARCHAR(30) NOT NULL,
    scheduled_at            TIMESTAMP NOT NULL,
    timezone                VARCHAR(50) NOT NULL DEFAULT 'UTC',
    status                  VARCHAR(30) NOT NULL,
    related_lead_id         UUID,
    related_appointment_id  UUID,
    attempts                INTEGER NOT NULL DEFAULT 0,
    max_attempts            INTEGER NOT NULL DEFAULT 3,
    last_attempt_at         TIMESTAMP,
    voice_session_id        UUID,
    version                 BIGINT NOT NULL DEFAULT 0,
    created_at              TIMESTAMP NOT NULL,
    updated_at              TIMESTAMP NOT NULL,
    CONSTRAINT fk_outbound_call_schedules_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_outbound_call_schedules_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE,
    CONSTRAINT fk_outbound_call_schedules_voice_session FOREIGN KEY (voice_session_id)
        REFERENCES voice_sessions (id) ON DELETE SET NULL
);
-- related_lead_id/related_appointment_id are deliberately plain UUID columns with no FK: leads
-- and appointments already outlive far more than an outbound call schedule row, and this mirrors
-- this schema's existing precedent of not adding a hard FK for a purely-informational cross-
-- reference (see V16/V18's identical reasoning for tool/appointment linkage).
CREATE INDEX idx_outbound_call_schedules_status_scheduled_at ON outbound_call_schedules (status, scheduled_at);
CREATE INDEX idx_outbound_call_schedules_organization_id ON outbound_call_schedules (organization_id);

-- Do-not-call registry. Tenant-scoped: the same phone number opting out of one organization's
-- calls says nothing about another organization's right to call it. Once present, a number here
-- must block ALL future outbound attempts for that organization -- checked by OutboundCallService
-- before every single call, scheduled or immediate ("Call Now").
CREATE TABLE do_not_call_entries (
    id               UUID PRIMARY KEY,
    organization_id  UUID NOT NULL,
    phone_number     VARCHAR(30) NOT NULL,
    reason           VARCHAR(500),
    recorded_at      TIMESTAMP NOT NULL,
    created_at       TIMESTAMP NOT NULL,
    updated_at       TIMESTAMP NOT NULL,
    CONSTRAINT uq_do_not_call_entries_org_phone UNIQUE (organization_id, phone_number),
    CONSTRAINT fk_do_not_call_entries_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE
);

-- Voice-specific usage, tracked SEPARATELY from llm_usage_records -- telephony minutes and LLM
-- tokens are two different cost dimensions and must never be conflated (see the phase's own
-- explicit requirement). LLM calls placed during a voice session still go through the existing,
-- unmodified LlmUsageGuard/llm_usage_records for token accounting; this table exists purely so a
-- future voice-minutes billing model has a clean, independent source of truth to sum.
CREATE TABLE voice_usage_records (
    id                  UUID PRIMARY KEY,
    organization_id     UUID NOT NULL,
    agent_id            UUID NOT NULL,
    voice_session_id    UUID NOT NULL,
    direction           VARCHAR(20) NOT NULL,
    duration_seconds    INTEGER NOT NULL,
    provider            VARCHAR(30) NOT NULL,
    status              VARCHAR(30) NOT NULL,
    created_at          TIMESTAMP NOT NULL,
    CONSTRAINT fk_voice_usage_records_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_voice_usage_records_voice_session FOREIGN KEY (voice_session_id)
        REFERENCES voice_sessions (id) ON DELETE CASCADE
);
CREATE INDEX idx_voice_usage_records_organization_created_at ON voice_usage_records (organization_id, created_at);

-- conversations.channel already exists (added by V22) -- add VOICE as a value at the
-- application layer only (it is a plain VARCHAR column, not a DB-level enum/check constraint),
-- so no schema change is needed here to support it.
