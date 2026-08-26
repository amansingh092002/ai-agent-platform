-- Phase N: Model Router + Cost Optimization. Purely additive column changes -- no new tables (the
-- model catalog itself is centralized in application.yaml's app.llm.models.catalog, per the
-- phase's own "for V1, application config may be sufficient" guidance), no existing table's
-- pre-existing columns touched. V1-V26 are never modified.

-- ModelRoutingMode.FIXED is the default, so EVERY existing agent (and every agent created without
-- specifying it) keeps its exact pre-Phase-N behavior: only the agent's own configured
-- provider/model is ever used -- see Agent's Javadoc.
ALTER TABLE agents ADD COLUMN model_routing_mode VARCHAR(20) NOT NULL DEFAULT 'FIXED';
ALTER TABLE agents ADD COLUMN preferred_model_tier VARCHAR(20);
ALTER TABLE agents ADD COLUMN max_model_tier VARCHAR(20);

-- Enriches the existing LLM_CALL trace step (see the phase's own "add a dedicated trace step only
-- if it adds value; otherwise enrich existing LLM_CALL metadata" requirement) -- never a second
-- trace hierarchy. Nullable: every trace step recorded before this phase, and every non-LLM_CALL
-- step type, simply has no routing metadata.
ALTER TABLE agent_trace_steps ADD COLUMN model_tier VARCHAR(20);
ALTER TABLE agent_trace_steps ADD COLUMN route_reason VARCHAR(100);

-- Extends Phase L's evaluation domain (see the phase's own "extend EvaluationScorer, do not
-- replace it" requirement) -- an evaluation case may now additionally assert which model tier a
-- routed call was expected to select.
ALTER TABLE evaluation_cases ADD COLUMN expected_model_tier VARCHAR(20);
