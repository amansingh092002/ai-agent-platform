-- Phase Q1.1: extends the existing Phase L evaluation platform so a journey scenario can be
-- evaluated through the REAL Journey/Agent runtime in safe dry-run mode -- no second evaluation
-- engine, no second dry-run mechanism. Purely additive: new nullable columns on the existing
-- evaluation_cases/evaluation_results tables. V1-V32 are never modified.

-- ============================================================================
-- evaluation_cases: which kind of case this is, plus the journey-specific
-- setup/assertions. All nullable/defaulted so every existing case row (every
-- one of them a CHAT case today) keeps behaving EXACTLY as before.
-- ============================================================================

ALTER TABLE evaluation_cases ADD COLUMN case_type VARCHAR(20) NOT NULL DEFAULT 'CHAT';

-- Setup: which journey + trusted trigger event to fire.
ALTER TABLE evaluation_cases ADD COLUMN journey_id UUID;
ALTER TABLE evaluation_cases ADD COLUMN trigger_type VARCHAR(30);
-- An operator/test-controlled, already-isolated Customer to reuse instead of creating a fresh one
-- -- lets a case exercise a specific pre-configured response-history/opt-out/identity state (see
-- CustomerChannelIdentity) without inventing per-case identity schema. No FK: this row lives in a
-- different aggregate the evaluation harness only ever reads, mirroring journey_steps'
-- on_true_step_id precedent of no DB-level FK for an application-validated reference.
ALTER TABLE evaluation_cases ADD COLUMN test_customer_id UUID;
-- Section 9: after triggering, also simulate the customer replying via the REAL
-- JourneyResponseListener path (never a faked status mutation).
ALTER TABLE evaluation_cases ADD COLUMN simulate_customer_reply BOOLEAN NOT NULL DEFAULT FALSE;
-- Bounds how many process() steps the evaluation harness will drive before giving up -- a
-- deterministic per-case safety net independent of (and in addition to) JourneyExecutionRunner's
-- own production max-transitions ceiling.
ALTER TABLE evaluation_cases ADD COLUMN max_journey_steps INTEGER NOT NULL DEFAULT 20;

-- Assertions.
ALTER TABLE evaluation_cases ADD COLUMN expected_journey_started BOOLEAN;
ALTER TABLE evaluation_cases ADD COLUMN expected_journey_status VARCHAR(20);
ALTER TABLE evaluation_cases ADD COLUMN expected_stage VARCHAR(30);
ALTER TABLE evaluation_cases ADD COLUMN expected_step_order INTEGER;
ALTER TABLE evaluation_cases ADD COLUMN expected_selected_channel VARCHAR(30);
ALTER TABLE evaluation_cases ADD COLUMN expected_condition_result BOOLEAN;
ALTER TABLE evaluation_cases ADD COLUMN expected_skipped_reason VARCHAR(30);
ALTER TABLE evaluation_cases ADD COLUMN expected_next_step_order INTEGER;
ALTER TABLE evaluation_cases ADD COLUMN expected_journey_outcome VARCHAR(60);

-- ============================================================================
-- evaluation_results: the journey execution this case's run produced, so the
-- frontend can link straight to the existing Journey Execution detail page --
-- exactly like the existing trace_id already links to the Trace detail page.
-- ============================================================================

ALTER TABLE evaluation_results ADD COLUMN journey_execution_id UUID;
