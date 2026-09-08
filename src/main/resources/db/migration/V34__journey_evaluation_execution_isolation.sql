-- Phase Q1.1 safety fix (found via manual E2E, section 25): a JourneyExecution created by
-- journey evaluation is a REAL row in journey_executions -- indistinguishable from a production
-- execution to the REAL, unmodified JourneyScheduler, which polls this table every
-- app.journey.scheduler.poll-interval-seconds regardless of who created a row. Without this
-- column, the production scheduler could win a race against the evaluation harness's own
-- dry-run-aware drive-forward loop and claim an evaluation execution for a REAL (non-dry-run)
-- process() call -- defeating section 2's entire safety rule. This column, set atomically at
-- execution-creation time (never as a separate follow-up write), lets claimDue's WHERE clause
-- structurally exclude evaluation rows from the production scheduler's claim, and a new,
-- evaluation-only claim query require exactly the opposite.

ALTER TABLE journey_executions ADD COLUMN is_evaluation BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_journey_executions_is_evaluation ON journey_executions (is_evaluation) WHERE is_evaluation = TRUE;
