-- Phase Q1: Journey Intelligence Upgrade -- real CONDITION branching, complete Customer 360
-- timeline linkage, and smart next-best-channel selection. Purely additive: new nullable columns
-- on existing tables, two new small tables, and one safe, trusted-relationship backfill. V1-V31
-- are never modified.

-- ============================================================================
-- Real CONDITION branching + smart channel selection mode -- all nullable/
-- defaulted so every existing journey_steps row (and therefore every already-
-- frozen JourneyExecution.stepsSnapshot) keeps behaving EXACTLY as before
-- (section 40's backward-compatibility requirement). No FK on
-- on_true_step_id/on_false_step_id -- see JourneyStep's Javadoc for why
-- (mirrors journey_action_attempts.step_id's identical reasoning: the live
-- step graph is fully replaced on every journey edit, and validation of
-- branch targets is an application-layer concern, enforced at save time by
-- CustomerJourneyService, not a database constraint).
-- ============================================================================

ALTER TABLE journey_steps ADD COLUMN condition_field VARCHAR(60);
ALTER TABLE journey_steps ADD COLUMN condition_operator VARCHAR(30);
ALTER TABLE journey_steps ADD COLUMN condition_value VARCHAR(500);
ALTER TABLE journey_steps ADD COLUMN on_true_step_id UUID;
ALTER TABLE journey_steps ADD COLUMN on_false_step_id UUID;
ALTER TABLE journey_steps ADD COLUMN channel_selection_mode VARCHAR(20) NOT NULL DEFAULT 'FIXED';
ALTER TABLE journey_steps ADD COLUMN action_hint VARCHAR(20);

-- One row per CONDITION step evaluation -- the "operator-facing detail" section 44 asks for
-- (field/operator/result/nextStep), and the durable half of section 9's "trace" requirement (the
-- other half is a plain log line -- see JourneyExecutionRunner's Javadoc for why a full second
-- trace hierarchy was not built for this). No idempotency ceremony needed: a duplicate log row
-- from a hypothetical retried worker has no external side effect, unlike a duplicate message/call.
CREATE TABLE journey_condition_evaluations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    execution_id UUID NOT NULL REFERENCES journey_executions (id) ON DELETE CASCADE,
    step_id UUID NOT NULL,
    condition_field VARCHAR(60) NOT NULL,
    condition_operator VARCHAR(30) NOT NULL,
    condition_value VARCHAR(500),
    result BOOLEAN NOT NULL,
    next_step_id UUID,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_journey_condition_evaluations_execution_id ON journey_condition_evaluations (execution_id);

-- ============================================================================
-- Complete Customer 360 timeline: Conversation/Appointment gain a nullable
-- customer_id. Backfilled ONLY from an already-trusted relationship this
-- application itself established (a Lead's own conversation_id + customer_id,
-- and an Appointment's own conversation_id) -- never guessed from name/phone
-- text (section 13/14/48's explicit "do not guess" requirement). Any
-- conversation/appointment with no such trusted path stays NULL.
-- ============================================================================

ALTER TABLE conversations ADD COLUMN customer_id UUID REFERENCES customers (id) ON DELETE SET NULL;
CREATE INDEX idx_conversations_customer_id ON conversations (customer_id);

UPDATE conversations c
SET customer_id = l.customer_id
FROM leads l
WHERE l.conversation_id = c.id
  AND l.customer_id IS NOT NULL
  AND c.customer_id IS NULL;

ALTER TABLE appointments ADD COLUMN customer_id UUID REFERENCES customers (id) ON DELETE SET NULL;
CREATE INDEX idx_appointments_customer_id ON appointments (customer_id);

UPDATE appointments a
SET customer_id = c.customer_id
FROM conversations c
WHERE c.id = a.conversation_id
  AND c.customer_id IS NOT NULL
  AND a.customer_id IS NULL;

-- ============================================================================
-- Smart next-best-channel: an explicit customer preference (never overrides
-- entitlement/consent -- see ChannelEntitlementResolver's Javadoc) and simple,
-- incrementally-updated per-channel response history. Counters, not a heavy
-- interaction-log table -- see CustomerChannelIdentity's Javadoc for why this
-- is sufficient for section 22's "messages sent / replies / response rate"
-- example without a new high-volume table.
-- ============================================================================

ALTER TABLE customers ADD COLUMN preferred_channel VARCHAR(30);

ALTER TABLE customer_channel_identities ADD COLUMN messages_sent INTEGER NOT NULL DEFAULT 0;
ALTER TABLE customer_channel_identities ADD COLUMN replies_received INTEGER NOT NULL DEFAULT 0;
ALTER TABLE customer_channel_identities ADD COLUMN last_message_sent_at TIMESTAMP;
ALTER TABLE customer_channel_identities ADD COLUMN last_reply_at TIMESTAMP;

-- ============================================================================
-- Scheduler recovery (section 47) -- when this execution was actually claimed,
-- so a stuck PROCESSING row (a crashed worker) can be detected by age rather
-- than left stuck forever. See JourneyScheduler's Javadoc for the deliberately
-- conservative recovery rule (never blindly retry an ambiguous side effect).
-- ============================================================================

ALTER TABLE journey_executions ADD COLUMN processing_started_at TIMESTAMP;

-- The human-readable explanation behind a smart selection (section 33) -- kept separate from the
-- existing short reason_code (an entitlement decision code like NOT_SUBSCRIBED) so neither
-- meaning is overloaded.
ALTER TABLE journey_action_attempts ADD COLUMN selection_reason VARCHAR(500);
