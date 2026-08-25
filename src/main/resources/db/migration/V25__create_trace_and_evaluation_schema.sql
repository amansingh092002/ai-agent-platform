-- Phase L: Agent Evaluation + Trace/Replay Platform. Adds ONE observability model
-- (agent_traces/agent_trace_steps) covering every channel and execution mode -- see AgentTrace's
-- Javadoc for why this is deliberately not a per-channel table -- plus an evaluation domain that
-- executes real conversations against the existing AgentRuntime with no real external side
-- effects (see ToolExecutionContext.dryRun). Purely additive: no existing table (V1-V24) is
-- altered except for one new nullable column on approval_requests.

CREATE TABLE agent_traces (
    id                    UUID PRIMARY KEY,
    organization_id       UUID NOT NULL,
    agent_id              UUID NOT NULL,
    conversation_id       UUID,
    channel               VARCHAR(30) NOT NULL,
    execution_type        VARCHAR(30) NOT NULL,
    status                VARCHAR(30) NOT NULL,
    started_at            TIMESTAMP NOT NULL,
    completed_at          TIMESTAMP,
    duration_ms           BIGINT,
    request_id            VARCHAR(100),
    total_input_tokens    INTEGER NOT NULL DEFAULT 0,
    total_output_tokens   INTEGER NOT NULL DEFAULT 0,
    total_tokens          INTEGER NOT NULL DEFAULT 0,
    estimated_cost_usd    NUMERIC(12, 6),
    cost_estimated        BOOLEAN NOT NULL DEFAULT FALSE,
    error_code            VARCHAR(100),
    error_message_safe    VARCHAR(500),
    version               BIGINT NOT NULL DEFAULT 0,
    created_at            TIMESTAMP NOT NULL,
    updated_at            TIMESTAMP NOT NULL,
    CONSTRAINT fk_agent_traces_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_agent_traces_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);
-- No FK to conversations: conversations are never deleted in this application (same precedent as
-- approval_requests, V17), and an EVALUATION/REPLAY trace's conversation is created purely to
-- reuse ChatService, disposable, and not itself a durable domain object worth an FK.

CREATE INDEX idx_agent_traces_organization_id_created_at ON agent_traces (organization_id, created_at DESC);
CREATE INDEX idx_agent_traces_agent_id ON agent_traces (agent_id);
CREATE INDEX idx_agent_traces_conversation_id ON agent_traces (conversation_id);

CREATE TABLE agent_trace_steps (
    id                UUID PRIMARY KEY,
    trace_id          UUID NOT NULL,
    step_type         VARCHAR(30) NOT NULL,
    name              VARCHAR(150),
    success           BOOLEAN NOT NULL DEFAULT TRUE,
    started_at        TIMESTAMP,
    duration_ms       BIGINT,
    input_summary     VARCHAR(1000),
    output_summary    VARCHAR(1000),
    input_tokens      INTEGER,
    output_tokens     INTEGER,
    model             VARCHAR(100),
    provider          VARCHAR(30),
    error_message     VARCHAR(500),
    sequence_number   INTEGER NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    CONSTRAINT fk_agent_trace_steps_trace FOREIGN KEY (trace_id) REFERENCES agent_traces (id) ON DELETE CASCADE
);

CREATE INDEX idx_agent_trace_steps_trace_id_sequence ON agent_trace_steps (trace_id, sequence_number);

-- Links a paused approval back to the trace it originated from, so ApprovalService can append the
-- resume's steps and finalize the SAME trace once a human decision resolves it (see
-- ApprovalService#reviseAndExecute). Nullable: an approval created before this phase, or one
-- whose originating trace write failed (tracing is best-effort -- see TraceRecorder), simply has
-- no linked trace.
ALTER TABLE approval_requests ADD COLUMN trace_id UUID;

CREATE TABLE evaluation_datasets (
    id                UUID PRIMARY KEY,
    organization_id   UUID NOT NULL,
    agent_id          UUID NOT NULL,
    name              VARCHAR(200) NOT NULL,
    description       VARCHAR(1000),
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    version           BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_evaluation_datasets_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_evaluation_datasets_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);

CREATE INDEX idx_evaluation_datasets_organization_id ON evaluation_datasets (organization_id);

CREATE TABLE evaluation_cases (
    id                        UUID PRIMARY KEY,
    dataset_id                UUID NOT NULL,
    input                     VARCHAR(4000) NOT NULL,
    expected_tool             VARCHAR(150),
    forbid_tool               VARCHAR(150),
    expected_answer_hints     TEXT,
    forbidden_answer_hints    TEXT,
    max_latency_ms            BIGINT,
    max_total_tokens          INTEGER,
    max_estimated_cost_usd    NUMERIC(12, 6),
    require_approval          BOOLEAN NOT NULL DEFAULT FALSE,
    enabled                   BOOLEAN NOT NULL DEFAULT TRUE,
    created_at                TIMESTAMP NOT NULL,
    updated_at                TIMESTAMP NOT NULL,
    version                   BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_evaluation_cases_dataset FOREIGN KEY (dataset_id) REFERENCES evaluation_datasets (id) ON DELETE CASCADE
);

CREATE INDEX idx_evaluation_cases_dataset_id ON evaluation_cases (dataset_id);

CREATE TABLE evaluation_runs (
    id                UUID PRIMARY KEY,
    organization_id   UUID NOT NULL,
    dataset_id        UUID NOT NULL,
    agent_id          UUID NOT NULL,
    status            VARCHAR(30) NOT NULL,
    started_at        TIMESTAMP NOT NULL,
    completed_at      TIMESTAMP,
    total_cases       INTEGER NOT NULL DEFAULT 0,
    passed            INTEGER NOT NULL DEFAULT 0,
    failed            INTEGER NOT NULL DEFAULT 0,
    errored           INTEGER NOT NULL DEFAULT 0,
    created_at        TIMESTAMP NOT NULL,
    version           BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_evaluation_runs_organization FOREIGN KEY (organization_id) REFERENCES organizations (id) ON DELETE CASCADE,
    CONSTRAINT fk_evaluation_runs_dataset FOREIGN KEY (dataset_id) REFERENCES evaluation_datasets (id) ON DELETE CASCADE,
    CONSTRAINT fk_evaluation_runs_agent FOREIGN KEY (agent_id) REFERENCES agents (id) ON DELETE CASCADE
);

CREATE INDEX idx_evaluation_runs_organization_id ON evaluation_runs (organization_id);
CREATE INDEX idx_evaluation_runs_dataset_id ON evaluation_runs (dataset_id);

CREATE TABLE evaluation_results (
    id                    UUID PRIMARY KEY,
    run_id                UUID NOT NULL,
    case_id               UUID NOT NULL,
    trace_id              UUID,
    status                VARCHAR(30) NOT NULL,
    score                 NUMERIC(5, 2),
    evaluator_result_json TEXT,
    latency_ms            BIGINT,
    total_tokens          INTEGER,
    estimated_cost_usd    NUMERIC(12, 6),
    failure_reason        VARCHAR(1000),
    created_at            TIMESTAMP NOT NULL,
    CONSTRAINT fk_evaluation_results_run FOREIGN KEY (run_id) REFERENCES evaluation_runs (id) ON DELETE CASCADE,
    CONSTRAINT fk_evaluation_results_case FOREIGN KEY (case_id) REFERENCES evaluation_cases (id) ON DELETE CASCADE
);

CREATE INDEX idx_evaluation_results_run_id ON evaluation_results (run_id);

-- RBAC: read access to traces/evaluations, and a separate authority to create/run evaluations
-- (which executes real conversations through AgentRuntime, dry-run but still LLM-cost-bearing) --
-- matching APPROVAL_MANAGE's precedent (V17) of a dedicated permission for a meaningfully
-- different authority than AGENT_MANAGE.
INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'TRACE_VIEW',        'View agent execution traces', now(), now()),
    (gen_random_uuid(), 'EVALUATION_VIEW',   'View evaluation datasets, runs, and results', now(), now()),
    (gen_random_uuid(), 'EVALUATION_MANAGE', 'Create evaluation datasets/cases and run evaluations', now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN', 'MEMBER')
  AND p.code IN ('TRACE_VIEW', 'EVALUATION_VIEW', 'EVALUATION_MANAGE');

-- VIEWER: read-only, matching its existing "view everything, manage nothing" precedent (V2).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name = 'VIEWER'
  AND p.code IN ('TRACE_VIEW', 'EVALUATION_VIEW');
