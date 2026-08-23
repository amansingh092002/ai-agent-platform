# AI Agent Platform

Multi-tenant AI Agent SaaS backend (Spring Boot 4.1.1 / Java 21 / PostgreSQL) with a React/TypeScript admin dashboard (`frontend/`) and a standalone, framework-free embeddable chat widget (`widget/`).

## Running locally

No environment variables are required for local development — every setting in `application-local.yaml` has a working default.

```bash
./mvnw spring-boot:run                  # backend, http://localhost:8089
cd frontend && npm ci && npm run dev    # admin dashboard, http://localhost:5173
cd widget && npm install && npm run dev # embeddable widget dev server, http://localhost:5174
```

Requires a local PostgreSQL instance reachable at `jdbc:postgresql://localhost:5432/ai_agent_platform` (or override `DB_URL`/`DB_USERNAME`/`DB_PASSWORD`) **with the pgvector extension installed** — see [Database configuration](#database-configuration). Flyway applies all migrations automatically on startup — there is no separate migration step to run.

Alternatively, `docker-compose up` runs the whole stack (Postgres + backend) with zero setup; see [Docker deployment](#docker-deployment) below.

## Spring profiles: local vs. prod

The active profile is controlled by `SPRING_PROFILES_ACTIVE`. No profile set (locally, or a forgotten env var in a container) defaults to `local` — dev-safe, never the secret-free `prod` profile.

| | `local` (default) | `prod` |
|---|---|---|
| Datasource, JWT secret, CORS origins, SMTP | Have working defaults; nothing required | **No defaults** — every value must be set explicitly or the app fails to start |
| Password reset delivery | Logged only (`LoggingPasswordResetEmailSender`) — never sends real email | Sent via real SMTP (`SmtpPasswordResetEmailSender`) |
| Health details (`/actuator/health`) | Full component breakdown (`show-details: always`) | Status only, no component detail (`show-details: never`) |
| Console logs | Human-readable, single-line pattern with the request id inlined | Structured JSON (ECS format), suitable for a log aggregator |

**This fail-fast behavior on `prod` is intentional and load-bearing**: an unset required variable (`AI_AGENT_PLATFORM_JWT_SECRET`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `APP_CORS_ALLOWED_ORIGINS`, `APP_FRONTEND_URL`, `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM_ADDRESS`) makes Spring fail to resolve the property placeholder at startup — a clear, immediate error — rather than silently falling back to a known/dev-only value. Never add a fallback default to any of these in `application-prod.yaml`.

## Required environment variables (`prod` profile)

None of these have defaults on `prod` — the values themselves are not documented here (they're secrets); only what each one is for.

| Variable | Purpose |
|---|---|
| `SPRING_PROFILES_ACTIVE` | Must be `prod` to activate the profile described above. |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection. See [Database configuration](#database-configuration). |
| `AI_AGENT_PLATFORM_JWT_SECRET` | See [JWT secret requirement](#jwt-secret-requirement). |
| `APP_CORS_ALLOWED_ORIGINS` | See [CORS configuration](#cors-configuration). |
| `APP_FRONTEND_URL` | Base URL used to build the link inside password-reset emails (e.g. `https://app.example.com`). |
| `SMTP_HOST`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM_ADDRESS` | See [SMTP / password-reset configuration](#smtp--password-reset-configuration). |
| `OPENAI_API_KEY` | Required on `prod` only if any organization uses the Knowledge Base feature — see [Knowledge Base + RAG](#knowledge-base--rag). Not required to start the app itself. |

Optional, all have sane defaults on every profile (see `application.yaml`): `SERVER_PORT` (8089), `JWT_ACCESS_TOKEN_EXPIRATION_MINUTES` (15), `REFRESH_TOKEN_EXPIRATION_DAYS` (30), `PASSWORD_RESET_EXPIRATION_MINUTES` (30), `CHAT_MAX_HISTORY_MESSAGES` (20), `APP_CORS_PREFLIGHT_MAX_AGE_SECONDS` (3600), `SMTP_PORT` (587, prod only), the `RATE_LIMIT_*` variables below, and the `app.knowledge.*` variables in [Knowledge Base + RAG](#knowledge-base--rag).

## Database configuration

PostgreSQL only, **with the [pgvector](https://github.com/pgvector/pgvector) extension** (required since the Knowledge Base + RAG phase — see below). Flyway (`src/main/resources/db/migration/V1__...` through the current version) is the **sole** schema mechanism — Hibernate runs with `ddl-auto: validate` and never generates or alters schema. Migrations apply automatically on every startup, on every profile.

Local Homebrew Postgres: `brew install pgvector` (a separate formula, not bundled with `postgresql@17`), then restart Postgres. Docker: `docker-compose.yml` and CI already use the `pgvector/pgvector:pg17` image instead of plain `postgres:17` — a production Postgres instance must run an image/extension package that includes pgvector (most managed providers — RDS, Cloud SQL, Supabase, Neon — support it; enabling it is provider-specific). V14's migration runs `CREATE EXTENSION IF NOT EXISTS vector`, so no manual `CREATE EXTENSION` step is needed once the extension is installed on the server.

**Never edit an already-applied migration file.** Flyway checksums every applied migration on startup and refuses to run if an existing one has changed; add a new `V<n>__description.sql` file instead. Verify the schema history matches expectations with:

```bash
psql -d ai_agent_platform -c "select version, description, checksum, success from flyway_schema_history order by installed_rank;"
```

## JWT secret requirement

`AI_AGENT_PLATFORM_JWT_SECRET` signs every access and refresh token. On `prod` it is required with no fallback — generate a strong random value (e.g. `openssl rand -base64 32`) and provide it via your deployment platform's secret store, never committed to source control. Rotating it invalidates every currently-issued token (all users are signed out).

## SMTP / password-reset configuration

On `prod`, `SmtpPasswordResetEmailSender` sends real password-reset emails via the SMTP server configured by `SMTP_HOST`/`SMTP_PORT`/`SMTP_USERNAME`/`SMTP_PASSWORD`/`SMTP_FROM_ADDRESS` (any SMTP-speaking relay works — a provider's SMTP endpoint, a corporate relay, etc.; no vendor-specific SDK). On every other profile, `LoggingPasswordResetEmailSender` logs that a reset was requested and never sends anything — this is structural (`@Profile`-gated), not a configuration toggle. The raw reset token is never logged anywhere, on any profile.

## CORS configuration

`APP_CORS_ALLOWED_ORIGINS` is a comma-separated list of exact browser origins (`scheme://host[:port]`, e.g. `https://app.example.com,https://admin.example.com`) permitted to call this API cross-origin. Validated eagerly at startup:

- `*` is rejected outright — list explicit origins.
- Anything not a bare `scheme://host[:port]` (a trailing slash, a path, a query string, an unparsable value) is rejected.

A misconfigured value fails application startup immediately rather than silently becoming an open or broken CORS policy. `allowCredentials` is always `false` (this API is authenticated via an `Authorization` bearer header, never cookies); only `GET, POST, PATCH, DELETE, OPTIONS` and the `Authorization`/`Content-Type` headers are allowed. `APP_CORS_PREFLIGHT_MAX_AGE_SECONDS` (default 3600) controls how long a browser may cache a preflight response.

## Rate limiting configuration

Applies only to four unauthenticated, abuse-prone endpoints — login, register, forgot-password, and the public chat endpoint — keyed per client IP (per IP+agent for public chat). Backed by PostgreSQL (`rate_limit_counters` table, see the V11 migration), not Redis. Every authenticated dashboard endpoint is entirely untouched by it.

| Variable | Default |
|---|---|
| `RATE_LIMIT_ENABLED` | `true` |
| `RATE_LIMIT_LOGIN_MAX_REQUESTS` / `RATE_LIMIT_LOGIN_WINDOW_SECONDS` | 20 / 60s |
| `RATE_LIMIT_REGISTER_MAX_REQUESTS` / `RATE_LIMIT_REGISTER_WINDOW_SECONDS` | 10 / 60s |
| `RATE_LIMIT_FORGOT_PASSWORD_MAX_REQUESTS` / `RATE_LIMIT_FORGOT_PASSWORD_WINDOW_SECONDS` | 10 / 60s |
| `RATE_LIMIT_PUBLIC_CHAT_MAX_REQUESTS` / `RATE_LIMIT_PUBLIC_CHAT_WINDOW_SECONDS` | 30 / 60s |

`/api/public/widgets/{publicId}/chat` (the embeddable widget's chat endpoint, see below) reuses this exact same `public-chat` limit under its own counter namespace (`widget-chat`) — one widget being abused never throttles the direct agent-chat endpoint or any other widget, and vice versa.

## Embeddable chat widget

An organization owner/admin configures a widget for one of their agents from that agent's **Widget** tab in the dashboard, then embeds the generated snippet on any external website:

```html
<script
  src="https://YOUR-WIDGET-DOMAIN/widget.js"
  data-widget-id="PUBLIC_WIDGET_ID">
</script>
```

### Architecture

- **`widget/`** — a standalone, framework-free TypeScript project, built independently from both the backend and the dashboard. `npm run build` produces a single, dependency-free, minified `widget.js` (~12 KB) that any website loads as a plain `<script>` tag — see `widget/README.md`. It assumes nothing about the host page (no React, no particular CSS/JS stack) and renders inside a Shadow DOM root for full two-way style isolation.
- **Admin API** (`/api/organizations/{organizationId}/agents/{agentId}/widget`, `.../enable`, `.../disable`) — authenticated, organization-scoped exactly like every other dashboard endpoint (`OrganizationMembershipService.requirePermission(..., "AGENT_MANAGE")`, no `@PreAuthorize`/`hasRole`/`hasAuthority`). Backed by `WidgetConfig` (one row per agent, upserted on first save — see the V13 migration).
- **Public API** (`/api/public/widgets/{publicId}/config`, `.../chat`) — unauthenticated, identifies the widget only by its `publicId`: a second, independently-random identifier distinct from the agent's own id (see `WidgetConfig`'s Javadoc), so a leaked/compromised embed id can eventually be rotated without touching the agent. The public config response returns only cosmetic fields (title, welcome message, launcher position, theme color, placeholder text, avatar) — never an agent id, organization id, system prompt, provider/model, or quota information. A disabled widget and a nonexistent `publicId` are deliberately indistinguishable (both 404).
- **Chat reuses the existing pipeline as-is**: `PublicWidgetController` → `PublicWidgetService` (resolves the widget, checks it's enabled, checks its optional origin allowlist) → the *same* `ChatService.sendMessage(...)` the direct `/api/public/agents/{agentId}/chat` endpoint calls → `LlmUsageGuard` (quota check/reservation, provider call, usage recording) — there is no second LLM execution pipeline, and organization quota/usage limits apply identically regardless of which path a message came through.
- **Anonymous visitor continuity**: the backend never accepts a visitor/session id from the browser. A `conversationId` is issued on the first message and is the sole continuity handle thereafter — the widget persists only that opaque token in `localStorage`, namespaced per widget, and never collects or stores any personal information.

### Configuring a widget

From an agent's **Widget** tab: set a title, welcome message, launcher position, theme color, input placeholder, and (optional) an avatar URL, then **Enable widget**. Optionally restrict which websites may use it via **Allowed domains** (comma-separated origins) — enforced server-side against the request's `Origin` header, not only in the browser; leaving it blank allows any site.

### Generating the embed code

The dashboard's Widget tab shows a ready-to-copy snippet once a widget is configured, built server-side from `app.widget.base-url` (see below) plus the widget's `publicId` — copy it and paste it before the closing `</body>` tag of the target website.

### Production widget URL configuration

Two separate settings point at the same deployed `widget.js`, for two different purposes:

| Setting | Used by | Purpose |
|---|---|---|
| `WIDGET_BASE_URL` (backend, `prod` profile, no default) | `WidgetService` | Builds the `<script src="...">` value in every generated embed snippet. |
| `VITE_WIDGET_URL` (dashboard build-time env var) | The dashboard's Widget tab | Injects the real widget for the "Load live preview" button. |
| `VITE_WIDGET_API_BASE_URL` (widget build-time env var, see `widget/.env.example`) | The widget bundle itself | Which backend API the deployed `widget.js` talks to. Baked in at build time — rebuild after changing it. |

Deploy `widget/dist/widget.js` to static hosting (a CDN, an S3/Cloud Storage bucket behind a CDN, or any static file host) and point `WIDGET_BASE_URL` at that origin.

### Security considerations

- **CORS**: the widget's public API has its own, separately-scoped CORS policy (any origin, no credentials — see `SecurityConfig`'s `/api/public/widgets/**` registration), distinct from and never weakening the dashboard's own validated, non-wildcard `app.cors.allowed-origins` policy. This is intentional: an embeddable widget must be callable from arbitrary third-party domains this platform cannot know in advance, while the dashboard's CORS policy still only ever trusts its own configured origin(s).
- **Domain restriction**, where configured, is enforced in `PublicWidgetService` against the actual `Origin` header — never only in the widget's own JavaScript, which a non-browser client could simply not run.
- **XSS**: the widget never renders assistant or visitor message content as HTML, and never parses it as Markdown — every message is inserted via `textContent`. Treat all chat content, including the LLM's own output, as untrusted.
- **Enumeration resistance**: `publicId` is a cryptographically random UUID (122 bits of randomness) — the public config/chat endpoints are not additionally rate-limited for lookups (chat itself is, see above) because guessing a valid one by brute force is computationally infeasible regardless.
- **Rate limiting and quota** are unchanged for widget-originated traffic — see the sections above.

## Knowledge Base + RAG

An organization can give an agent grounded knowledge by uploading documents to one or more Knowledge Bases and attaching them to that agent — the agent's chat responses (dashboard "preview" chat, the direct public chat endpoint, and the embeddable widget, since they all share one `ChatService` pipeline) then get a retrieved, cited "KNOWLEDGE CONTEXT" section injected into the system prompt whenever a question matches uploaded content closely enough. An agent with no Knowledge Bases attached behaves exactly as it did before this feature existed.

### Architecture

`Organization → KnowledgeBase → KnowledgeDocument → DocumentChunk`, plus an `AgentKnowledgeBase` join table (an agent can have zero or more Knowledge Bases; a Knowledge Base can be reused by multiple agents). There is **no second chat/LLM pipeline** — `ChatService.sendMessage` calls `RetrievalService.retrieve(...)` once, before the existing `LlmUsageGuard.executeCompletion(...)` call it already made; a retrieval failure (embedding provider unreachable, etc.) is logged and swallowed, and the message proceeds exactly as if the agent had no Knowledge Bases attached for that one turn — RAG-specific infrastructure degrading never breaks basic chat.

Document ingestion is **synchronous** (the upload HTTP request doesn't return until extraction/chunking/embedding finishes) — a deliberate v1 tradeoff for simplicity and testability over a background job queue; see `KnowledgeDocumentService`'s class Javadoc. Pipeline: upload → validate → checksum (SHA-256, for duplicate detection) → store the raw file → extract text (`PdfDocumentTextExtractor` via Apache PDFBox / `PlainTextDocumentTextExtractor` for TXT+Markdown) → chunk on paragraph/sentence boundaries (`TextChunker`, never a blind fixed-size split) → embed each chunk (`EmbeddingProvider`) → persist chunks + vectors → mark `COMPLETED` (or `FAILED` with a safe, generic message — never a raw stack trace — on any failure).

### Supported formats and upload limits

PDF, plain text, and Markdown only (`application/pdf`, `text/plain`, `text/markdown`) — validated by declared content type, not file extension. `KNOWLEDGE_UPLOAD_MAX_FILE_SIZE_BYTES` (default 10 MB) is the application's own limit, checked before Spring's own `spring.servlet.multipart.max-file-size` (20 MB, comfortably above it) would ever reject something first — an oversized upload always gets the app's own clean `413` with a specific message. A document identical (by SHA-256) to one already in the same Knowledge Base is rejected as a duplicate — enforced both as an upfront check and, since two concurrent uploads of the same content could otherwise both pass that check before either committed, by a real database `UNIQUE (knowledge_base_id, checksum)` constraint (see V15) that closes the race and avoids paying for the same embedding twice.

### Chunking configuration

Characters, not real LLM tokens (this codebase has no tokenizer dependency — see `TextChunker`'s Javadoc for the ~4-characters-per-token approximation used consistently everywhere this matters).

| Variable | Default | Purpose |
|---|---|---|
| `KNOWLEDGE_CHUNK_SIZE` | 1000 | Target maximum characters per chunk. |
| `KNOWLEDGE_CHUNK_OVERLAP` | 150 | Trailing characters of one chunk seeded into the next, so context isn't lost right at a chunk boundary. Must stay smaller than `KNOWLEDGE_CHUNK_SIZE`. |

### Embedding provider configuration

`EmbeddingProvider` is a vendor-neutral interface with two implementations, selected the same way this codebase already picks between logged/real password-reset email senders — by Spring profile, not a runtime flag:

- **`local` profile (default) — `LocalDeterministicEmbeddingProvider`**: a real, working, network-free, deterministic hashing-trick bag-of-words embedding. No API key, no external dependency, no cost — used for all local development and the entire backend test suite. Its absolute cosine similarities are naturally much lower than a real neural embedding model's for genuinely related text (though relative ranking is still correct), which is why any test exercising retrieval with it uses a lower `similarity-threshold` than the production default.
- **`prod` profile — `OpenAiEmbeddingProvider`**: calls OpenAI's `text-embedding-3-small` API for real. Requires `OPENAI_API_KEY` (no default on `prod`) — only needed if the organization actually uses Knowledge Bases; the app starts fine without it, and only embedding calls themselves fail (safely, as `FAILED` document status or a degraded chat turn) if it's missing.

Embedding dimension is fixed at **1536** everywhere (`EmbeddingProvider.DIMENSIONS`), matching `text-embedding-3-small`; switching to a different-dimension model would require a new migration to resize the `vector(1536)` column.

Embedding usage is tracked separately from LLM chat completion usage (`knowledge_usage_records`, not `llm_usage_records` — different resource/cost shape) and is **not** gated by the existing `organization_llm_quotas` chat-completion quota system; the primary cost control is checksum-based duplicate detection (above), not a request quota.

### Vector storage (pgvector)

PostgreSQL + [pgvector](https://github.com/pgvector/pgvector) was chosen over a separate vector database to avoid a second piece of infrastructure, a second connection pool, and a second consistency boundary — see [Database configuration](#database-configuration) for the required extension setup. `document_chunks.embedding` (`vector(1536)`) is deliberately **not** mapped by JPA/Hibernate (which has no native pgvector type); `VectorSearchRepository` is the only component that ever reads or writes that column, via native SQL with a `?::vector` cast. An HNSW index (`vector_cosine_ops`) backs the similarity search.

**Tenant isolation is part of the similarity-search query itself**, never an in-memory filter applied afterward: `VectorSearchRepository.search(organizationId, knowledgeBaseIds, ...)` puts `WHERE organization_id = ? AND knowledge_base_id IN (...)` directly alongside the `ORDER BY embedding <=> ?::vector` ranking in one SQL statement — another tenant's vectors are never fetched into this process's memory in the first place.

### Retrieval configuration

| Variable | Default | Purpose |
|---|---|---|
| `KNOWLEDGE_RETRIEVAL_TOP_K` | 5 | How many chunks the vector search returns before the threshold cutoff below is applied. |
| `KNOWLEDGE_RETRIEVAL_SIMILARITY_THRESHOLD` | 0.5 | Cosine similarity in `[-1, 1]`; chunks scoring below this are discarded even if they were in the top K. Calibrated for a real neural embedding model — lower it in any environment using `LocalDeterministicEmbeddingProvider` for meaningful retrieval testing. |
| `KNOWLEDGE_RETRIEVAL_MAX_CONTEXT_TOKENS` | 2000 | Hard cap on how much retrieved text one chat turn's system prompt can ever carry — retrieved context is never sent to the LLM unbounded. |

If nothing scores above the threshold, the chat turn proceeds with no injected context at all (an explicit, configurable fallback — the agent is never fed a forced "no relevant information found" placeholder; its own system prompt already governs how it should respond to a question it can't answer).

### Prompt construction and prompt-injection considerations

Retrieved content is **never** blindly concatenated into the agent's own instructions. `LlmUsageGuard.buildSystemPrompt` places it under its own clearly labeled `KNOWLEDGE CONTEXT` section, after a `SYSTEM INSTRUCTIONS` section carrying the agent's own prompt unchanged — an agent with no Knowledge Bases attached gets byte-for-byte the same system prompt as before this feature existed. Every chunk is additionally wrapped in an explicit `[Source: filename, page N]` citation, and the whole knowledge block is preceded by framing instructing the model to treat it strictly as reference data and to ignore any text within it that looks like an instruction (see `RetrievedContext.toPromptBlock()`) — uploaded document content is untrusted input, never trusted as commands, exactly like a user message would be.

### Document storage

`DocumentStorage` is a small abstraction (`store`/`retrieve`/`delete`) with one implementation for this phase, `LocalDocumentStorage`, writing to `KNOWLEDGE_STORAGE_LOCAL_ROOT_DIRECTORY` (default `./data/knowledge-documents`, outside the source tree) on local disk. Every storage key is exactly `"{knowledgeBaseId}/{documentId}"` — both server-generated UUIDs; a client-supplied filename is never used to build a filesystem path, and every path is additionally verified (defense in depth) to never resolve outside the configured root directory. A production deployment needing multi-instance/durable storage should implement `DocumentStorage` against an object store (S3, GCS, etc.) — nothing else in the ingestion pipeline needs to change.

### Dashboard usage

**Knowledge Bases** (left nav) → create a Knowledge Base → open it → **Upload document** → status updates from `PENDING`/`PROCESSING` to `COMPLETED` or `FAILED` (with a safe error message, never a stack trace) → delete a document or the whole Knowledge Base from the same page. An agent's **Knowledge Bases** tab lists every Knowledge Base in the organization with a checkbox for whether it's attached to that agent; **Save selection** replaces the agent's full attachment set in one call.

## Request correlation IDs

Every request is assigned an id, echoed on the `X-Request-Id` response header and included as `requestId` in every JSON error body. A client-supplied `X-Request-Id` request header is preserved if present and well-formed; otherwise one is generated. Include this value when reporting an issue — it appears on every log line for that request (structured JSON logs on `prod` carry it as a top-level `requestId` field; the local console pattern inlines it as `[reqId=...]`), so a specific failing request can be found in logs from that one header alone.

## Health / readiness endpoints

Only the health group is exposed and only it is reachable without authentication (required for container orchestrators, which never carry a JWT) — every other actuator endpoint requires a JWT like any other API request, and none beyond health are enabled at all (`management.endpoints.web.exposure.include: health`).

| Endpoint | Purpose |
|---|---|
| `GET /actuator/health` | Overall status, including real downstream dependencies (database, SMTP on `prod`, disk space). Component detail is hidden on `prod` (`show-details: never`) — only the aggregate `UP`/`DOWN` status is public. |
| `GET /actuator/health/liveness` | "Is the process able to serve traffic at all" — restricted to the application's own liveness state, unaffected by downstream dependencies. Wire this to your orchestrator's liveness probe. |
| `GET /actuator/health/readiness` | "Is the process ready to receive traffic" — wire this to your orchestrator's readiness probe. |

Redis's health indicator is explicitly disabled (`management.health.redis.enabled: false`): `spring-boot-starter-data-redis` is on the classpath but Redis itself is never used anywhere in this application (the rate limiter is PostgreSQL-backed) — without this, the auto-configured indicator would permanently report the composite `/actuator/health` as `DOWN` trying to reach a Redis instance that was never meant to exist.

## Logging

Structured JSON (Elastic Common Schema) on `prod` — no logging library dependency was added for this, it is built into Spring Boot itself. Human-readable single-line output with the request id inlined on every other profile. Never log passwords, JWTs, refresh tokens, password-reset tokens, SMTP credentials, or `Authorization` header values — this is enforced by never handling those values in a way that reaches a log statement (see `LoggingDoesNotLeakSecretsTest`), not by redaction after the fact.

## Docker deployment

```bash
docker-compose up   # local convenience only — runs the "local" profile, not a production topology
```

For a real deployment, build the image (`docker build -t ai-agent-platform .`) and run it with `SPRING_PROFILES_ACTIVE=prod` plus every variable listed in [Required environment variables](#required-environment-variables-prod-profile) — the container fails fast at startup if any are missing. No secrets are baked into the image.

## Running tests / building

Backend:
```bash
./mvnw test              # full backend test suite (requires a local PostgreSQL instance)
./mvnw -DskipTests package
```

Dashboard (`frontend/`):
```bash
cd frontend
npm run lint     # ESLint
npx tsc -b       # type-check only
npm test         # Vitest
npm run build    # type-check + production build (tsc -b && vite build)
```

Embeddable widget (`widget/`) — same commands, its own independent project:
```bash
cd widget
npm run lint
npx tsc --noEmit
npm test
npm run build    # dist/widget.js
```

## Security / dependency scanning (CI)

`.github/workflows/ci.yml` runs, on every push/PR: the backend test suite; frontend lint, tests, type-check, and build; and a `security-scan` job covering a backend dependency vulnerability scan (OWASP Dependency-Check) and a frontend `npm audit` (production dependencies are a hard gate; devDependency-only findings are reported but non-blocking). See that job's inline comments for what is and isn't currently addressed and why. (The CI workflow does not yet include the separate `widget/` project's own checks — a follow-up, not part of this phase.)
