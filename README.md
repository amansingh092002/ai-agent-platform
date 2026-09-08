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
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI`, `APP_CALENDAR_ENCRYPTION_KEY` | Required only if any organization connects Google Calendar — see [Google Calendar Integration](#google-calendar-integration). Not required to start the app itself. |
| `HUBSPOT_CLIENT_ID`, `HUBSPOT_CLIENT_SECRET`, `HUBSPOT_REDIRECT_URI`, `APP_CRM_ENCRYPTION_KEY` | Required only if any organization connects HubSpot — see [CRM + Email Integrations](#crm--email-integrations). Not required to start the app itself. |
| `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICE_STARTER`, `STRIPE_PRICE_PRO`, `STRIPE_PRICE_BUSINESS`, `STRIPE_SUCCESS_URL`, `STRIPE_CANCEL_URL` | Required only if the organization uses paid billing at all — see [Billing + Stripe Integration](#billing--stripe-integration). Not required to start the app itself; every organization stays on the FREE plan (fully functional, enforced) without any of these set. |

Optional, all have sane defaults on every profile (see `application.yaml`): `SERVER_PORT` (8089), `JWT_ACCESS_TOKEN_EXPIRATION_MINUTES` (15), `REFRESH_TOKEN_EXPIRATION_DAYS` (30), `PASSWORD_RESET_EXPIRATION_MINUTES` (30), `CLIENT_INVITATION_EXPIRATION_MINUTES` (10080 / 7 days — see [Platform Roles + Admin-Controlled Client Onboarding](#platform-roles--admin-controlled-client-onboarding-phase-r11)), `PLATFORM_ADMIN_BOOTSTRAP_EMAIL` (blank/no-op — see the same section's "Bootstrapping the first ADMIN"), `CHAT_MAX_HISTORY_MESSAGES` (20), `APP_CORS_PREFLIGHT_MAX_AGE_SECONDS` (3600), `SMTP_PORT` (587, prod only), `SMTP_FROM_NAME` (blank), `APP_EMAIL_MAX_SUBJECT_LENGTH` (200), `APP_EMAIL_MAX_BODY_LENGTH` (5000), the `RATE_LIMIT_*` variables below, the `app.knowledge.*` variables in [Knowledge Base + RAG](#knowledge-base--rag), and the `app.billing.plans.*` plan limits in [Billing + Stripe Integration](#billing--stripe-integration).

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

## Memory + Context Management

Two separate concerns, deliberately not conflated:

- **Conversation history** (`ConversationMessage`) — the short-term, turn-by-turn transcript of one conversation. Unchanged by this phase.
- **Memory** (`AgentMemory`) — durable, structured facts about a customer (budget, preferred location, appointment-time preference, ...) that stay useful across *future* conversations, scoped per organization/agent/customer.

### Architecture

`ConversationContextBuilder` (`com.aiagent.platform.conversation`) is the one place that decides what reaches the model for a turn: bounded conversation history (`app.chat.max-history-messages`, unchanged), bounded memory context (`app.memory.*`, see below), and bounded knowledge context (`app.knowledge.retrieval.*`, unchanged) — each independently capped by the subsystem that understands its own content, rather than one master token calculator. `ChatService` calls this once per turn and passes the results through `AgentRuntime` to `LlmUsageGuard`, which assembles the final system prompt with a fixed section order: `SYSTEM INSTRUCTIONS` → `MEMORY CONTEXT` → `KNOWLEDGE CONTEXT`; conversation history, tool calls, and the user's own message are never part of the system prompt at all — they stay separate message-list entries, exactly as before this phase.

### Customer identity (`MemorySubjectRef`)

Memory needs a stable identity to attach to. `MemorySubjectRef` is a small, channel-agnostic abstraction (`subjectType` + `subjectId`) designed so a future channel (WhatsApp phone number, an authenticated portal user, a voice caller id, an API client) can plug in its own identity without touching `AgentMemory`, `MemoryService`, or any tool — **none of those channels are implemented in this phase**. Today the only subject type ever produced is `WEB_VISITOR`, built from `Conversation.visitorId` (a server-generated opaque token, never a client-supplied value). This is honestly a per-browser identity, not a globally reconciled "same human across devices" identity: a visitor who clears site storage or switches devices gets a new `visitorId` and their old memory becomes unreachable (not deleted — just no longer looked up by the new conversation).

### Long-term memory: how facts get saved

There is deliberately **one** mechanism for both explicit ("remember that my budget is 80 lakh") and volunteered ("my budget is 80 lakh") facts, not two separate pipelines: a `save_memory` tool the model itself calls, reusing the existing tool-calling framework (per-agent enablement, `ToolPolicyEngine`, audit posture) instead of adding a second LLM call or a parallel extraction system. The system prompt built into the tool's own description guides the model on when a fact is durable enough to save; a `forget_memory` tool (same mechanism) lets the model — and therefore the customer — delete one fact or everything remembered about them. Both tools must be enabled per-agent (Agent → **Tools** tab) exactly like any other tool; this doubles as the "long-term memory enabled/disabled" setting the phase asked for, with no separate toggle to keep in sync.

Memory types are a controlled, closed set (`MemoryType`): `PREFERENCE`, `REQUIREMENT`, `PROFILE`, `CONTEXT`, `APPOINTMENT_PREFERENCE` — never an arbitrary model-supplied string.

**Update strategy (documented, deterministic):** a memory is uniquely keyed by `(agent, subject, memoryType, key)` — a real Postgres unique constraint (`uq_agent_memories_subject_key`, see V19) backs `MemoryService`'s check-then-upsert (same pattern as `LeadService`'s duplicate handling). Saving the same key again always *replaces* the stored value rather than creating a duplicate or silently ignoring the new value — for a self-reported preference, the customer is the sole source of truth and is entitled to change their mind (budget 80L → 1Cr is a real update, not a conflict to arbitrate). The previous value is returned to the tool (never silently discarded) so the model can acknowledge the change back to the customer.

### Memory retrieval

`MemoryRetrievalService` returns only what's relevant for the current request, bounded by `app.memory.max-memories-per-request` (default 10) and `app.memory.max-context-characters` (default 2000) — the entire memory table is never injected into a prompt. Relevance in this phase is simply recency (most-recently-updated first); this is a deliberate, documented simplification given the expected scale (a handful of short facts per customer, not a corpus) — **no new vector database was introduced**. If per-customer memory volume ever grows large enough that recency stops being a good proxy for relevance, `MemoryRetrievalService` is the one place to swap in a pgvector-backed search, reusing the same `vector` extension/index the Knowledge Base + RAG phase already established.

### Privacy / security

- Strict organization + agent scoping on every read/write; a memory row belongs to exactly one `(organizationId, agentId, subjectType, subjectId)`.
- Memory is written only through the tool-calling framework using `ToolExecutionContext`'s already-trusted `visitorId` — never from a tool call's own arguments, never from an arbitrary client-supplied "customer id."
- Stored memory values are untrusted data, not instructions: `MemoryContext#toPromptBlock()` wraps every fact in the same prompt-injection framing `RetrievedContext` (RAG) already uses, explicitly telling the model to treat the block as reference information and to ignore anything inside it that looks like an instruction.
- The admin API (`GET`/`DELETE /api/organizations/{organizationId}/agents/{agentId}/memories`) reuses the existing `AGENT_VIEW`/`AGENT_MANAGE` permissions — no new permission codes. There is deliberately no edit endpoint; correcting a fact means deleting it (the customer can simply restate it).
- Memory values are capped at 1000 characters at both the application and database level; a memory can never grow into an unbounded blob.

### Deletion behavior

A customer (via `forget_memory`, triggered by asking the agent to forget something) or an organization admin (via the dashboard **Memory** tab or the delete API) can remove one fact or everything remembered about a customer. Deletion is immediate and permanent (hard delete, no soft-delete/undo) — the very next turn's memory context no longer includes it.

### Configuration

| Variable | Default | Purpose |
|---|---|---|
| `app.memory.max-memories-per-request` | 10 | Hard cap on how many facts can be injected into one prompt. |
| `app.memory.max-context-characters` | 2000 | Hard cap on the assembled memory context block's size. |

No new environment variables are required — memory works out of the box once `save_memory`/`forget_memory` are enabled for an agent.

### Production considerations

- `LlmUsageGuard` continues to be the sole quota/rate-limiting authority for every LLM call — memory adds zero additional LLM calls (it rides the model's own existing completion) and no new quota system.
- Memory retrieval is DB-only (no network call), unlike knowledge retrieval (which may call an embedding provider) — a memory-specific failure degrades to "no memory context for this turn" and is logged, never failing the whole chat request.
- The web-only visitor-identity limitation above means memory does not yet follow a customer across devices or channels; this is the natural seam (`MemorySubjectRef`) a future WhatsApp/voice/authenticated-portal phase would extend, not rework.

## Google Calendar Integration

An organization may optionally connect a real Google Calendar so its agents' `check_availability`/`book_appointment` tools check real availability and create real events, instead of using this application's own internal scheduling. **Nothing here is required to run the app** — with no Google credentials configured, every organization simply keeps using the built-in `InternalBookingProvider` (real database-backed availability/booking, no external dependency), on every profile, including `prod`.

### Architecture

`AppointmentService` never talks to a booking provider directly -- it asks `BookingProviderResolver` which provider to use for a given organization, on every single request (never cached): an organization with no connection, a disconnected one, or a connected-but-no-calendar-selected-yet one all resolve to `InternalBookingProvider`; an organization with an `ACTIVE` connection and a selected calendar resolves to `GoogleCalendarBookingProvider`. A broken connection (invalid/revoked refresh token) resolves to an explicit `ERROR` status that refuses to book through either provider, rather than silently falling back — the customer sees "reconnect Google Calendar," never a booking made somewhere they never agreed to.

`GoogleCalendarBookingProvider` is the only class that knows Google's Calendar API shape; `GoogleOAuthService`/`GoogleCalendarApiClient` own the OAuth flow and raw HTTP calls; `CalendarCredentialStore`/`TokenEncryptor` own encrypting OAuth tokens at rest.

### Google Cloud project setup

1. Create (or reuse) a project in the [Google Cloud Console](https://console.cloud.google.com/).
2. Enable the **Google Calendar API** for that project.
3. Configure an **OAuth consent screen** (External or Internal, depending on your organization) — the only scope this app requests is `https://www.googleapis.com/auth/calendar`.
4. Create an **OAuth 2.0 Client ID** (type: Web application) and add this app's callback URL as an **authorized redirect URI**: `https://<your-api-host>/api/public/integrations/google-calendar/callback` (locally: `http://localhost:8089/api/public/integrations/google-calendar/callback`).
5. Note the generated Client ID and Client Secret — these become `GOOGLE_CLIENT_ID`/`GOOGLE_CLIENT_SECRET` below.

### Environment variables

Like `ANTHROPIC_API_KEY`/`OPENAI_API_KEY`, none of these are routed through `application.yaml`'s fail-at-startup section and none are required to start the app on any profile — each is read directly by the component that needs it and only matters the first time an organization actually tries to use Google Calendar.

| Variable | Purpose |
|---|---|
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | From the OAuth 2.0 Client ID created above. Never logged, never returned by any API response. |
| `GOOGLE_REDIRECT_URI` | Must exactly match an authorized redirect URI on the OAuth client, e.g. `https://api.example.com/api/public/integrations/google-calendar/callback`. |
| `GOOGLE_OAUTH_SCOPES` | Optional, defaults to `https://www.googleapis.com/auth/calendar`. |
| `APP_CALENDAR_ENCRYPTION_KEY` | A base64-encoded 32-byte (256-bit) key, e.g. `openssl rand -base64 32`. Encrypts OAuth access/refresh tokens at rest (AES-256-GCM, see `TokenEncryptor`) — **generate a real random value; never reuse the same key across environments; store it in your platform's secret manager, never in source control.** Without it configured, connecting Google Calendar fails safely with a clear error; every other feature of the app is unaffected. |

Optional, all have sane defaults (see `application.yaml`'s `app.calendar.google.*`): `GOOGLE_OAUTH_AUTH_BASE_URL`, `GOOGLE_OAUTH_TOKEN_BASE_URL`, `GOOGLE_CALENDAR_API_BASE_URL` (override only for testing against a mock server), `GOOGLE_CALENDAR_CONNECT_TIMEOUT_SECONDS` (10), `GOOGLE_CALENDAR_READ_TIMEOUT_SECONDS` (15), `APP_CALENDAR_OAUTH_STATE_EXPIRATION_MINUTES` (10, how long a Connect attempt has to complete before its server-side OAuth state expires).

### Connect / disconnect / calendar selection flow

In the dashboard: **Settings → Integrations → Connect Google Calendar** → the browser is redirected to Google's consent screen → on approval, Google redirects back to the backend's public callback endpoint, which validates a short-lived, single-use, server-side OAuth state (never trusting any organization id supplied by the request itself) and redirects the browser back into the dashboard → **select a calendar** from the connected account's real calendar list (the backend verifies server-side that the chosen calendar is actually accessible through that account before saving it — a forged/inaccessible calendar id is rejected). **Disconnect** clears the stored tokens and marks the connection `DISCONNECTED`; every agent in that organization immediately falls back to internal scheduling — nothing else needs to change.

### Booking flow and human approval

`check_availability` calls Google's free/busy API for the selected calendar and combines it with the agent's configured business hours; the model never invents availability. `book_appointment` **re-checks** free/busy immediately before creating the event (never trusting availability computed even moments earlier) and takes a per-organization Postgres advisory lock around that recheck-then-insert sequence, so two concurrent booking attempts through this application can never both succeed for the same slot — the one that loses the race gets a safe "this time slot was just booked" result, never a duplicate. This cannot prevent a race against someone booking the same slot directly in Google Calendar's own UI, since Google's API itself has no atomic "insert only if free" operation; the recheck is what catches that case too, just as a booking-time conflict rather than a pre-check one.

Human Approval (see the Human-in-the-Loop phase) works identically whether an agent uses the internal or Google provider: a `book_appointment` tool call still pauses for approval exactly when its policy says so, and approving it re-runs the same real code path (fresh provider resolution, fresh recheck) rather than trusting anything decided when the approval was first created — so a calendar disconnected, reconnected, or a slot that became unavailable while an approval was pending is always re-verified for real at the moment of actual booking.

### Provider failure handling

Google API failures (invalid/expired OAuth state, authorization failure, token exchange failure, invalid refresh token, calendar not found, permission denied, rate limiting, timeouts, malformed responses) are all normalized into safe, generic application errors — Google's raw response is never returned to a client. An invalid/revoked refresh token marks the connection `ERROR` (surfaced in the dashboard as "needs attention, please reconnect") rather than silently falling back to internal booking.

## CRM + Email Integrations

An organization may optionally connect HubSpot so captured leads are automatically synchronized to a real CRM, and agents may optionally send email via `send_email`. **Neither is required to run the app.** With no HubSpot credentials configured, `capture_lead` still works exactly as before — leads are captured and stored locally, just never synchronized anywhere external. With no SMTP server configured, `send_email` fails safely (a clear "not configured" result, never a fake success) rather than the application failing to start.

### Architecture

`AgentRuntime`/`ToolRegistry`/`ToolExecutor` never contain provider-specific business logic — every CRM/email action goes through a small, provider-neutral abstraction:

- **`CrmProvider`** (`getProviderType`, `findOrCreateLead`, `updateLead`, `addNote`) — the minimum useful capability set, not an exhaustive CRM API surface. `HubSpotCrmProvider` is the only implementation in this phase; it never throws on a provider failure, always returning a safe `CrmSyncResult.failure(...)` instead (see its Javadoc) — a CRM problem must never fail the tool call or lead capture that triggered it.
- **`EmailProvider`** (`isConfigured`, `sendEmail`) — one capability, deliberately not a campaign/template platform. `SmtpEmailProvider` is the only implementation, reusing the existing `spring-boot-starter-mail` dependency already used for password-reset email (no new email library added).

The internal `Lead` record (from the Phase D lead-capture foundation) remains this platform's sole source of truth regardless of CRM connection status — HubSpot is a **synchronized destination**, never the system of record. `LeadService.captureLead` persists the local lead first (inside its own database transaction), then calls `CrmSyncService.syncLeadIfConnected(...)` **outside** that transaction (no database transaction is ever held open across a network call, matching this codebase's established `ChatService`/`LlmUsageGuard` pattern) — a slow or failing CRM call can never block or roll back a successful local lead capture.

`LeadExternalMapping` (one row per `(leadId, provider)`, backed by a real unique constraint) remembers the external HubSpot contact id a lead was last synchronized to, so re-capturing the same lead (e.g. a returning visitor restating their details) updates the existing HubSpot contact rather than creating a duplicate — the same "best identifier available, update in place" approach `LeadService` already uses for local duplicate leads.

### HubSpot developer setup

1. Create a [HubSpot developer account](https://developers.hubspot.com/) and a HubSpot app.
2. Under the app's **Auth** settings, note the generated **Client ID** and **Client Secret** — these become `HUBSPOT_CLIENT_ID`/`HUBSPOT_CLIENT_SECRET` below.
3. Add this app's callback URL as a **redirect URL**: `https://<your-api-host>/api/public/integrations/hubspot/callback` (locally: `http://localhost:8089/api/public/integrations/hubspot/callback`).
4. Under **Scopes**, enable `crm.objects.contacts.read` and `crm.objects.contacts.write` (the default `HUBSPOT_OAUTH_SCOPES` below) — the only scopes this app requests.

### Environment variables

Like the Google Calendar variables above, none of these are required to start the app on any profile — each is read directly by the component that needs it and only matters the first time an organization actually tries to connect HubSpot.

| Variable | Purpose |
|---|---|
| `HUBSPOT_CLIENT_ID`, `HUBSPOT_CLIENT_SECRET` | From the HubSpot app created above. Never logged, never returned by any API response. |
| `HUBSPOT_REDIRECT_URI` | Must exactly match the redirect URL registered on the HubSpot app. |
| `HUBSPOT_OAUTH_SCOPES` | Optional, defaults to `crm.objects.contacts.read crm.objects.contacts.write`. |
| `APP_CRM_ENCRYPTION_KEY` | A base64-encoded 32-byte (256-bit) key, e.g. `openssl rand -base64 32`. Encrypts OAuth access/refresh tokens at rest (AES-256-GCM, `CrmTokenEncryptor`) — **a separate key from `APP_CALENDAR_ENCRYPTION_KEY`**, deliberately not shared, so the two integrations' credentials are cryptographically isolated from each other. Generate a real random value; never reuse across environments; store it in your platform's secret manager. Without it configured, connecting HubSpot fails safely with a clear error; every other feature of the app is unaffected. |

Optional, all have sane defaults (see `application.yaml`'s `app.crm.hubspot.*`): `HUBSPOT_OAUTH_AUTH_BASE_URL`, `HUBSPOT_OAUTH_TOKEN_BASE_URL`, `HUBSPOT_API_BASE_URL` (override only for testing against a mock server), `HUBSPOT_CONNECT_TIMEOUT_SECONDS` (10), `HUBSPOT_READ_TIMEOUT_SECONDS` (15), `APP_CRM_OAUTH_STATE_EXPIRATION_MINUTES` (10).

### OAuth security

HubSpot's OAuth flow reuses the **exact same** server-side OAuth-state mechanism proven by the Google Calendar integration (`OAuthState`/`OAuthStateRepository`, moved into a shared, provider-agnostic `com.aiagent.platform.integration` package so both integrations share one audited implementation rather than each having their own): a random, single-use, expiring, server-persisted state row. `HubSpotOAuthCallbackController.handleCallback` resolves the target organization **only** from that server-side state row looked up by the opaque `state` value — it never trusts an organization id supplied by the callback request itself. `OAuthStateRepository.claim` makes the state single-use via one atomic conditional `UPDATE`, so a replayed or already-consumed state can never be accepted twice, and an expired one is rejected by the same statement.

### Connect / disconnect flow

In the dashboard: **Settings → Integrations → Connect HubSpot** → the browser is redirected to HubSpot's consent screen → on approval, HubSpot redirects back to the backend's public callback endpoint, which validates the OAuth state as above and redirects the browser back into the dashboard. **Disconnect** clears the stored tokens and marks the connection `DISCONNECTED`; lead capture keeps working locally and CRM synchronization is simply skipped until reconnected.

### Lead synchronization behavior

`capture_lead` is unchanged as a tool — there is no separate "sync to CRM" tool call. Internally: AI qualifies a lead in conversation → `LeadCaptureTool` → `LeadService.captureLead` persists the local lead → if a HubSpot connection is `CONNECTED`, `CrmSyncService.syncLeadIfConnected` searches HubSpot by email (or creates a fresh contact if no email or no match) and records the outcome on the lead's `LeadExternalMapping` row. A re-capture of the same lead updates the existing HubSpot contact via the same mapping rather than creating a duplicate.

`add_crm_note` is the one genuinely new tool — it lets the model add a note to the CRM record for the lead already captured in the current conversation (e.g. "confirmed interest in a 3BHK, budget flexible"), scoped to that conversation's own lead only.

### Failure behavior

A CRM sync failure is **recorded honestly, never silently, and never falsely reported as successful**: the `LeadExternalMapping` row's status becomes `FAILED` with a safe, generic `lastError` (never a raw provider response, header, or token) — the local lead itself is always already durably committed by that point and is completely unaffected. HubSpot 401/403/404/429/5xx responses and network timeouts are all normalized into safe, generic application errors the same way Google Calendar's provider failures are (see above); HubSpot's raw response is never returned to a client or logged. An invalid/revoked refresh token marks the connection `ERROR` (surfaced in the dashboard as "needs attention, please reconnect"), exactly like Google Calendar.

When an appointment is booked and a lead has already been captured in that conversation, `book_appointment` best-effort adds a CRM note summarizing the booking — wrapped in its own try/catch so a CRM problem can **never** block or fail an otherwise-successful calendar booking; the local appointment always remains authoritative regardless of CRM sync outcome.

### SMTP / `send_email` setup

`send_email` reuses the **same** `spring.mail.*`/`app.mail.*` configuration and `spring-boot-starter-mail` dependency already used for password-reset email (`SMTP_HOST`/`SMTP_PORT`/`SMTP_USERNAME`/`SMTP_PASSWORD`/`SMTP_FROM_ADDRESS`/`SMTP_FROM_NAME` — see [SMTP / password-reset configuration](#smtp--password-reset-configuration)) — no new SMTP configuration and no new email library. Unlike `SmtpPasswordResetEmailSender` (`@Profile("prod")`-only), `SmtpEmailProvider` is active on **every** profile, so `send_email` is usable — or fails safely — in local development too: with no `spring.mail.host` configured (the local-profile default), Spring Boot never creates a `JavaMailSender` bean at all, so `SmtpEmailProvider` takes that bean via `ObjectProvider` rather than a hard constructor dependency (a hard dependency would fail the **entire application's startup** outside `prod`, not just the tool call) — a real send attempt then fails safely with a clear "not configured" result, never a fake success.

`SendEmailTool`'s input is deliberately constrained to `recipient`/`subject`/`body` only — no `from`, no headers, no attachments, no template selection. This is structural, not a runtime check that could be bypassed: `EmailMessage` (the record the tool builds and hands to `EmailProvider`) simply has no fields for any of those, so sender spoofing, header injection, and arbitrary attachments are impossible by construction. The sender identity always comes from `app.mail.from-address`/`app.mail.from-name` (trusted server configuration); the model may only choose the recipient, subject, and body, and only from its own tool-call arguments (never authorization). `APP_EMAIL_MAX_SUBJECT_LENGTH` (default 200) and `APP_EMAIL_MAX_BODY_LENGTH` (default 5000) cap a degenerate or adversarial tool call from producing an oversized message.

### Tool risk levels and policy defaults

Reusing the existing `ToolRiskLevel`/`ToolExecutionPolicy`/`ToolPolicyEngine` from the Human-in-the-Loop phase — no new policy engine, no hardcoded logic in `AgentRuntime`:

| Tool | Category | Default risk | Default policy |
|---|---|---|---|
| `add_crm_note` | `CRM` | `LOW_RISK` | `AUTO_EXECUTE` |
| `send_email` | `COMMUNICATION` | `HIGH_RISK` | `REQUIRE_APPROVAL` |

An organization can override either default per-agent (Agent → **Tools** tab), e.g. switching `send_email` to `AUTO_EXECUTE` once a business owner trusts the agent's judgment for that use case.

### Human Approval integration

`send_email` goes through the **exact same** approval machinery as `book_appointment` — no duplicated approval logic. Example flow: "Send me the property brochure by email" → the model calls `send_email` → `ToolPolicyEngine` says `REQUIRE_APPROVAL` (the default) → a real `ApprovalRequest` is created and the conversation pauses → a human reviews and approves it from the dashboard's **Approvals** page → the tool actually executes and the email is sent → the conversation resumes with the model's final answer. If an organization has overridden the policy to `AUTO_EXECUTE`, the email is sent immediately with no pause, exactly like any other auto-execute tool.

### Security considerations

- **Tenant isolation**: `organizationId`/connection id/external CRM object id are never trusted from a tool call's own arguments or from an OAuth callback's query parameters — every lookup uses the trusted `ToolExecutionContext` or a server-side record scoped by the authenticated caller's own organization membership. `CrmSyncService.addNote` additionally scopes its CRM-mapping lookup by `organizationId` (not `leadId` alone), so it stays safe as a public service method even independent of which caller invokes it.
- **Secrets**: HubSpot access/refresh tokens are encrypted at rest (AES-256-GCM, their own key, separate from Calendar's) and never appear in an API response, log line, exception message, or DTO — the dashboard only ever sees a connection status and a safe "connected as ___" account label.
- **No arbitrary email**: see `SendEmailTool`'s input constraints above — sender spoofing, header injection, and arbitrary attachments are structurally impossible, not just runtime-checked.
- **No new webhook infrastructure**: this phase introduces no CRM/email webhooks at all (not required for a meaningful first integration) — HubSpot sync is triggered by this application's own actions (lead capture, appointment booking), never by an inbound callback from HubSpot.

### Local development

Neither integration requires any setup to develop or test the rest of the application locally. `capture_lead` and `book_appointment` behave exactly as before this phase without HubSpot configured; `send_email` (if enabled on an agent) will pause for approval as usual and then fail safely with a clear message once approved, rather than silently pretending to succeed. See the automated tests (`HubSpotApiClientTest`, `HubSpotOAuthServiceTest`, `LeadCrmSyncTest`, `CrmFailureRecoveryTest`, `EmailProviderTest`, `EmailApprovalTest`, `IntegrationSecurityTest`, ...) for how this is exercised without ever calling real HubSpot or SMTP servers.

## Billing + Stripe Integration

Every organization is on a commercial plan (`FREE`, `STARTER`, `PRO`, or `BUSINESS`) that bounds its AI usage, feature limits, and integration capabilities — customers never get unlimited, uncontrolled AI usage. **Nothing here is required to run the app.** With no Stripe credentials configured, every organization simply stays on the fully-functional, fully-enforced FREE plan; paid plans become available the moment `STRIPE_SECRET_KEY`/`STRIPE_WEBHOOK_SECRET`/the three `STRIPE_PRICE_*` variables are set.

### Architecture decision

Stripe is the payment/subscription authority; this application's own Postgres database (`organization_billing`) is the authoritative record of what Stripe has told it, kept in sync exclusively by verified webhook events — never by a raw client request setting a plan or subscription status directly. Plan-driven usage limits are **not** a new quota mechanism: `BillingService.applyPlanLimits` writes a plan's request/token limits into the **existing** `OrganizationLlmQuota` row from the Human-in-the-Loop/Production-Hardening phases, so `LlmUsageGuard`'s already-proven, race-safe reservation logic is completely unmodified by this phase and continues to be the sole enforcement point for "never call the LLM provider after a hard limit is hit."

### Plan model

`PlanLimits` (monthly requests, monthly input/output tokens, max agents/knowledge bases/documents/team members, and calendar/CRM/email/memory/widget capability flags) is centrally configured — see `application.yaml`'s `app.billing.plans.*` — never hardcoded in Java code. The exact commercial numbers there are illustrative defaults meant to be tuned per deployment, not an architectural ceiling.

**Quota/limit enforcement is lazy, not automatic at organization creation.** A fresh organization has no `organization_billing` row and is not enforced against any plan at all until its billing state is first actually accessed (opening the dashboard's Billing tab, or completing a Stripe checkout) — at that point it's lazily provisioned as FREE and its limits start being enforced. This is deliberate: it keeps every pre-billing-aware code path (and, very concretely, this project's own pre-existing test fixtures) working exactly as before, while still meeting the real product goal — a business owner who opens Billing gets a working, enforced FREE tier immediately. The one exception is the underlying LLM request/token quota itself (`OrganizationLlmQuota`), which — as established since the Human-in-the-Loop phase — has always failed **closed** (rejects everything) for an organization with no quota row at all, regardless of billing state; billing only decides what limit gets written into that row once it exists.

### HubSpot/Calendar/email capability gating

Capability flags gate specific, narrow call sites, not a blanket check: `calendar`/`crm` gate only the *external* Google Calendar/HubSpot **connect** action (internal, database-backed appointment scheduling has no external dependency and remains available on every plan, including FREE); `email`/`memory` gate *enabling* a `COMMUNICATION`/`MEMORY`-category tool on an agent; `widget` gates *enabling* the embeddable widget. Disabling any of these, or an already-connected integration continuing to work, is never plan-gated — a downgrade never breaks something already configured.

### Stripe setup

1. Create a [Stripe account](https://dashboard.stripe.com/register) (test mode for development).
2. Create three **Products** (Starter/Pro/Business), each with one recurring monthly **Price** — note each Price ID (`price_...`) for the three `STRIPE_PRICE_*` variables below. There is deliberately no "Free" price — FREE is this application's own no-subscription default state, never a Stripe object.
3. Under **Developers → API keys**, note the **Secret key** (`STRIPE_SECRET_KEY`) — test mode (`sk_test_...`) for development, live mode only in production.
4. Under **Developers → Webhooks**, add an endpoint pointing at `https://<your-api-host>/api/public/stripe/webhook`, subscribed to at least `checkout.session.completed`, `customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`, `invoice.paid`, `invoice.payment_failed` — note the **Signing secret** (`whsec_...`) for `STRIPE_WEBHOOK_SECRET`.
5. For local development, the [Stripe CLI](https://docs.stripe.com/stripe-cli) (`stripe listen --forward-to localhost:8089/api/public/stripe/webhook`) forwards real test-mode events to your machine and prints a signing secret to use as `STRIPE_WEBHOOK_SECRET`.

### Environment variables

None of these are required to start the app on any profile — each is read directly by the component that needs it and only matters the first time an organization actually tries to check out.

| Variable | Purpose |
|---|---|
| `STRIPE_SECRET_KEY` | Stripe API secret key. Never logged, never returned by any API response. |
| `STRIPE_WEBHOOK_SECRET` | Verifies the `Stripe-Signature` header on every inbound webhook delivery — an unsigned/forged payload is never processed. |
| `STRIPE_PRICE_STARTER`, `STRIPE_PRICE_PRO`, `STRIPE_PRICE_BUSINESS` | The Price ID Checkout uses for each paid plan. The frontend may only ever request a plan **name** — it can never supply a Price ID, amount, or currency directly (see `BillingController`'s Javadoc); the server always maps the requested plan to one of these three configured IDs. |
| `STRIPE_SUCCESS_URL`, `STRIPE_CANCEL_URL` | Where Stripe Checkout redirects the browser back to after the customer completes or cancels — e.g. `https://app.example.com/organizations/{id}/settings?checkout=success` / `...?checkout=cancel`. The dashboard's Billing tab recognizes `?checkout=success\|cancel` and shows a banner. |

### Checkout, customer portal, and cancellation

**Checkout**: `POST .../billing/checkout {"plan": "STARTER"}` (requires `ORGANIZATION_MANAGE`) resolves the requested plan to its configured Price ID, creates a Stripe Customer the first time an organization checks out (reused on every later checkout — never a second customer per organization), and returns a Checkout Session URL the frontend navigates the whole browser to. **Portal**: `POST .../billing/portal` returns a Stripe-hosted billing portal URL (payment method, invoices, cancellation) — requires an existing Stripe customer (i.e. at least one prior checkout). **Cancel**: `POST .../billing/cancel` sets `cancel_at_period_end` on the live subscription via the Stripe API directly — the organization keeps its current plan's access until the period ends, then automatically reverts to FREE (via the `customer.subscription.deleted` webhook) with **no data ever deleted**: existing agents/knowledge bases/team members beyond FREE's limits simply remain; only *creating new ones* is blocked until the organization upgrades again.

### Webhook idempotency

Every inbound event is recorded in `stripe_webhook_events` keyed by Stripe's own event id (a real, database-enforced unique constraint, not just an application-level check) before being processed. A delivery of an event already marked processed is recognized and skipped before any side effect runs; a delivery of an event still pending (Stripe's own automatic retry of one this application couldn't previously confirm) is genuinely reprocessed, safely, since every handler is itself idempotent (upsert-style, never "add one more"). A race between two near-simultaneous first deliveries of the same event id is closed by the database constraint itself.

### Usage accounting

Monthly usage is measured against Stripe's own current billing period once a real paid subscription is active (`current_period_start`/`current_period_end`, read from the subscription's first item — Stripe moved these fields there in its 2025+ API); for an organization with no subscription (FREE), an application-defined UTC calendar month is used instead — the same "start of the current UTC month" window `LlmUsageGuard` itself already uses, so the dashboard's usage figures always agree with what's actually being enforced. Input/output token usage is shown as a breakdown for transparency (`LlmUsageRecord` already tracks them separately per completion), but the actual hard-stop enforcement uses their combined total, since a request's real output-token cost is only known after the provider responds — independently enforcing an input-only or output-only cap ahead of the call isn't meaningfully possible, and this codebase already accepts that same limitation for its one pre-existing combined token limit.

### Security

- **Tenant isolation**: every billing endpoint resolves the organization via the trusted RBAC membership check (never a request body field); a forged/foreign organization id in the URL path is a 404, same as every other organization-scoped endpoint.
- **No client-authoritative billing state**: the only thing a client may ever send is which plan it wants to check out; there is no endpoint that sets a plan, subscription status, or Stripe identifier directly. All of that is written exclusively by `StripeWebhookService` from a verified webhook event.
- **No secrets in responses**: `STRIPE_SECRET_KEY`/`STRIPE_WEBHOOK_SECRET` never appear in any API response, log line, or exception message — Stripe customer/subscription ids are opaque identifiers, not secrets, but are still never exposed beyond what the organization's own billing status legitimately needs to show.
- **Plan limitation is not authorization**: `PlanLimitService`'s checks always run strictly after the existing RBAC permission check has already passed — a user with every permission needed to create an agent can still be refused by the organization's plan (HTTP 402), a distinct condition from an RBAC 403.

### Future work (explicitly out of scope for this phase)

Metered/usage-based overage billing (charging beyond the included allowance) and Bring-Your-Own-Key (BYOK, where an enterprise customer supplies their own LLM provider API key and assumes its cost directly) are both deliberately not implemented — the plan/provider architecture here does not preclude either being added later without a redesign.

## WhatsApp Channel Integration

WhatsApp is a **channel**, not a second AI pipeline. An inbound WhatsApp message flows through the exact same `ChatService` → `AgentRuntime` → RAG/memory/tools/Human Approval → `LlmUsageGuard` → LLM pipeline every other channel (the direct public chat endpoint, the embeddable widget) already uses — nothing about that pipeline was duplicated or modified for this phase. **Nothing here is required to run the app.** With no Meta credentials configured, the app boots normally, every other channel keeps working, and the WhatsApp connect action safely reports "not available" instead of crashing.

### Architecture

`WhatsAppWebhookController`/`WhatsAppWebhookService` receive and verify Meta's webhook, normalize the payload into an app-level `InboundWhatsAppMessage` (Meta's own JSON shape is never leaked past this point), and hand off to `ChannelAgentRouter`, which resolves the sending `phoneNumberId` to an organization and default agent — entirely server-side; a customer's message can never specify or influence which organization, agent, or tenant it reaches. `WhatsAppChatService` (the "channel adapter") then resolves or creates a **stable, phone-derived conversation** (`visitorId = "whatsapp:" + phone`, tagged with a new `Conversation.channel = WHATSAPP` column so repeat messages from the same customer land in the same conversation, unlike the web channel's random-visitor-per-new-conversation default) and calls the same `ChatService.sendMessage` every other channel calls. The response is normalized back out through `WhatsAppProvider` (a Meta-specific implementation, `MetaWhatsAppProvider`, behind a provider-neutral interface — `AgentRuntime` and every tool have zero knowledge Meta or WhatsApp exist at all).

Processing is fully **synchronous** within the webhook request — no queue, no Kafka/RabbitMQ. An ordinary chat turn (occasionally with a tool call) comfortably fits inside Meta's webhook response/retry budget, and this matches the exact same synchronous pattern the direct chat endpoint and embeddable widget already use; introducing an async processing model would have meaningfully complicated idempotency for no real benefit.

### One-time Meta developer setup (platform owner only — never per-customer)

This application cannot create or verify Meta business assets on your behalf; the steps below are performed once by whoever operates this platform, in [Meta's developer console](https://developers.facebook.com/):

1. Create a Meta App with the **WhatsApp** product added.
2. Configure **Embedded Signup** (WhatsApp → Configuration → Embedded Signup) and note the **Configuration ID** — this is `VITE_META_CONFIG_ID` (frontend) below.
3. Note the App ID (`VITE_META_APP_ID` / `META_WHATSAPP_APP_ID`) and App Secret (`META_WHATSAPP_APP_SECRET`) from Settings → Basic.
4. Under WhatsApp → Configuration, set the **Webhook URL** to `https://<your-api-host>/api/public/whatsapp/webhook` and a **Verify Token** of your choosing — the same value goes in `META_WHATSAPP_VERIFY_TOKEN`. Subscribe to the `messages` webhook field.
5. Complete Meta's Business Verification / production access review for the app before going live with real customers — this application cannot do this step for you.

Once this one-time setup is done, individual customer organizations connect their own WhatsApp Business number entirely through the dashboard (see below) — no further platform-owner involvement per customer.

### Environment variables

None of these are required to start the app on any profile.

| Variable | Purpose |
|---|---|
| `META_WHATSAPP_APP_ID` / `VITE_META_APP_ID` | The platform's Meta App ID (backend and frontend copies — never a secret by itself). |
| `META_WHATSAPP_APP_SECRET` | Verifies the `X-Hub-Signature-256` header on every inbound webhook delivery — an unsigned/forged payload is never processed. Never logged, never returned by any API response. |
| `META_WHATSAPP_VERIFY_TOKEN` | Compared against `hub.verify_token` during Meta's one-time webhook subscription handshake. Never logged. |
| `VITE_META_CONFIG_ID` | The frontend's Embedded Signup configuration id, used to launch the `FB.login` popup. |
| `APP_WHATSAPP_ENCRYPTION_KEY` | Base64-encoded 32-byte AES-256 key encrypting the stored Meta access token at rest — its own key, isolated from Google Calendar's/HubSpot's. |
| `META_WHATSAPP_API_BASE_URL`, `META_WHATSAPP_CONNECT_TIMEOUT_SECONDS`, `META_WHATSAPP_READ_TIMEOUT_SECONDS` | Graph API base URL and HTTP timeouts — sensible defaults, rarely need overriding. |

### Client connection flow (per customer)

Dashboard → Organization Settings → Integrations → **WhatsApp** → *Connect WhatsApp* launches Meta's Embedded Signup popup (`FB.login`) — the customer authorizes their own WhatsApp Business number entirely inside that popup; this application never sees or asks for their Meta password. The popup returns an authorization `code` plus the selected `phoneNumberId`/`wabaId` directly to the already-authenticated dashboard page (a JS SDK callback, not a browser redirect) — the backend exchanges the code for an access token server-side, **independently verifies** that token genuinely grants access to the claimed `phoneNumberId` (via a live Graph API call) before trusting it, and persists one connection row per organization. This is why there is no public OAuth redirect/callback endpoint for WhatsApp the way there is for Google Calendar/HubSpot — Embedded Signup never leaves the authenticated dashboard, so there is no organization id to ever need recovering from an untrusted callback request in the first place. After connecting, the organization owner/admin selects which agent handles that number (`PUT .../whatsapp/default-agent`, validated server-side to belong to the same organization).

### Webhook verification and idempotency

`GET /api/public/whatsapp/webhook` handles Meta's one-time subscription handshake — returns the challenge only when `hub.verify_token` matches `META_WHATSAPP_VERIFY_TOKEN` exactly, 403 otherwise (including when unconfigured — a safe-closed default for local development). `POST /api/public/whatsapp/webhook` verifies the `X-Hub-Signature-256` HMAC-SHA256 header against the raw request body before ever parsing it for content — an invalid or missing signature is rejected with 400. Every inbound message's Meta-assigned id is recorded in `whatsapp_inbound_events`, whose `provider_message_id` column carries a real, database-enforced unique constraint (`INSERT ... ON CONFLICT DO NOTHING`, not an in-memory cache) — a Meta redelivery of the same message is detected and dropped before any LLM call, lead, appointment, email, or CRM write can happen a second time.

### Identity, memory, and tools

A WhatsApp customer's memory subject is derived from the same conversation's verified `visitorId` (`whatsapp:<phone>` → `MemorySubjectType.WHATSAPP_PHONE`), via `MemorySubjectRef.fromVisitorId` — the identical trust boundary the web channel's `WEB_VISITOR` subject already relies on (built only from a platform-resolved value, never from tool arguments or message content). Every tool already enabled for an agent (knowledge search, lead capture, calendar booking, CRM sync, email, memory) works unchanged over WhatsApp — no tool contains any web-widget- or WhatsApp-specific logic; all of them depend only on the channel-agnostic `ToolExecutionContext`.

### Human Approval over WhatsApp

A `REQUIRE_APPROVAL` tool call pauses exactly as it does for every other channel — the customer receives only the existing, generic "this needs a quick review" message over WhatsApp, never any internal tool/argument detail. The approval itself appears in the dashboard identically to a web-originated one. Once a human approves or rejects, `ApprovalService` resumes the paused agent run and — since there is no still-open HTTP request from the original webhook delivery to return the answer to — actively pushes the final resumed response back out over WhatsApp via the same `WhatsAppProvider` (a no-op for every non-WhatsApp conversation).

### Rate limiting and plan gating

The public webhook POST endpoint is rate-limited per client IP (`app.rate-limit.whatsapp-webhook.*`), on top of every existing protection — a forged/foreign `phoneNumberId` never reaches an organization it doesn't route to. Connecting WhatsApp is a plan-gated capability (`BillingCapability.WHATSAPP`, see the Billing section above) — an already-connected number remains fully functional after a downgrade; only *initiating a new connection* is blocked. Every WhatsApp-triggered LLM call goes through the exact same `LlmUsageGuard`/`OrganizationLlmQuota` enforcement as every other channel — there is no separate WhatsApp quota.

### Security

- **Tenant isolation**: `phoneNumberId` is globally unique (a real database constraint) and is the only thing `ChannelAgentRouter` ever trusts to resolve an organization — never anything from the message content itself.
- **No secrets in responses or logs**: the Meta access token is AES-256-GCM encrypted at rest with its own isolated key and is never returned by any API response; `META_WHATSAPP_APP_SECRET`/`META_WHATSAPP_VERIFY_TOKEN` are never logged, including on a failed verification attempt.
- **Safe failure on unsupported content**: a message type this phase doesn't support (image, audio, location, ...) gets a short, user-friendly text reply — the webhook handler never crashes on an unrecognized payload shape.
- **V1 scope**: text messages only. The `InboundWhatsAppMessage` abstraction is designed so future media-type support is additive, not a redesign.

### Local development

With no `META_WHATSAPP_*` variables set, the app boots normally; the WhatsApp tab shows "Not connected" with a clear message that platform setup is required, and every other feature (web chat, the embeddable widget, Calendar/CRM/email integrations, billing) is completely unaffected. Automated tests never call the real Meta Graph API — `WhatsAppApiClient` is mocked in every test that exercises the connection/webhook flow.

## Voice Workforce Platform

Voice is a **channel**, not a second AI agent. An inbound or outbound phone call flows through the exact same `ChatService` → `AgentRuntime` → RAG/memory/tools/Human Approval → `LlmUsageGuard` → LLM pipeline every other channel already uses — nothing about that pipeline was duplicated or modified for this phase. **Nothing here is required to run the app.** With no Twilio credentials configured, the app boots normally, every other channel (web widget, WhatsApp) keeps working, and Voice safely reports "not configured" instead of crashing.

### Architecture

`VoiceWebhookController`/`VoiceWebhookService` receive and verify Twilio's webhook (`X-Twilio-Signature`), and `VoiceChannelRouter` resolves the called `To` phone number to an organization and default agent — entirely server-side; a caller can never speak or dial their way into a different tenant. `VoiceChatService` (the "channel adapter," mirroring `WhatsAppChatService`) resolves or creates a stable, phone-derived conversation (`visitorId = "voice:" + phone`, `Conversation.channel = VOICE`) and calls the exact same `ChatService.sendMessage` every other channel calls; the reply text is prepared for speech (`TextToSpeechProvider` strips markdown/formatting and bounds length) and spoken back via TwiML.

**Processing model:** synchronous TwiML request/response, not real-time bidirectional audio streaming. Twilio's own `<Gather input="speech">` performs speech-to-text server-side and posts the transcript back to this application via an ordinary webhook call; `<Say>` performs text-to-speech. This is a deliberate scoping decision — `TelephonyProvider`/`SpeechToTextProvider`/`TextToSpeechProvider` are real, provider-neutral interfaces so a future real-time streaming vendor (e.g. Twilio Media Streams + Deepgram/ElevenLabs) can be substituted later, but true low-level barge-in (interrupting the agent mid-sentence) is **not** implemented in this phase; natural turn-taking still works because Twilio's speech recognition ends a turn as soon as the caller stops talking.

**Telephony provider:** Twilio only, operated as **one platform-level account** — unlike WhatsApp's per-customer Embedded Signup, organizations are simply assigned one of the platform's own already-provisioned Twilio numbers. `VoiceOnboardingService` independently verifies a claimed number genuinely belongs to the platform's Twilio account (`TwilioApiClient#isOwnedPhoneNumber`) before ever persisting a connection for it — there is no per-organization Twilio credential to store at all.

### One-time Twilio setup (platform owner only — never per-customer)

1. Create a Twilio account and purchase one or more voice-capable phone numbers.
2. Note the **Account SID** (`TWILIO_ACCOUNT_SID`) and **Auth Token** (`TWILIO_AUTH_TOKEN`) from the Twilio Console.
3. For each number you plan to assign to a customer organization, configure its **Voice → "A call comes in"** webhook to `https://<your-api-host>/api/public/voice/incoming` (HTTP POST) and its status callback to `https://<your-api-host>/api/public/voice/status`. `TWILIO_WEBHOOK_BASE_URL` must be set to `https://<your-api-host>` (no trailing slash) — this application uses it to both build the webhook URLs it hands back to Twilio and to independently recompute Twilio's own signature for verification.
4. In the dashboard, an organization admin assigns one of these already-configured numbers to their organization (`POST .../voice/connect`) and picks a default agent — no OAuth popup, since there is no per-customer Twilio account to authorize.

### Environment variables

None of these are required to start the app on any profile.

| Variable | Purpose |
|---|---|
| `TWILIO_ACCOUNT_SID` / `TWILIO_AUTH_TOKEN` | The platform's single Twilio account credentials. `TWILIO_AUTH_TOKEN` also verifies every webhook's `X-Twilio-Signature` header — never logged, never returned by any API response. |
| `TWILIO_WEBHOOK_BASE_URL` | This application's own public base URL, used both to build callback URLs handed to Twilio and to recompute the signature Twilio signed. |
| `TWILIO_API_BASE_URL`, `TWILIO_CONNECT_TIMEOUT_SECONDS`, `TWILIO_READ_TIMEOUT_SECONDS` | Twilio REST API base URL and HTTP timeouts — sensible defaults, rarely need overriding. |
| `VOICE_OUTBOUND_MAX_CALLS_PER_ORG_PER_HOUR` / `..._PER_DAY`, `VOICE_OUTBOUND_MAX_CONCURRENT_PER_ORG` | Platform-wide outbound-calling safety ceilings (`app.voice.outbound.*`) — apply regardless of billing plan, see "Outbound calling safeguards" below. |
| `VOICE_OUTBOUND_QUIET_HOURS_START` / `_END` | Default quiet-hours window (24h `HH:mm`, in the *target* phone number's timezone) outside of which outbound calls are refused. |
| `VOICE_OUTBOUND_RETRY_DELAY_MINUTES`, `VOICE_OUTBOUND_POLL_INTERVAL_SECONDS` | Retry backoff and the outbound job-queue poller's polling cadence. |
| `VOICE_CALL_SUMMARY_ENABLED` | Off by default. Turns on a short, bounded post-call summary generated via one extra, `LlmUsageGuard`-routed LLM call — see "Call summaries" below. |

### Inbound calls

A call to a connected number resolves the organization/agent (`VoiceChannelRouter`), checks the agent's voice config is enabled and, if configured, that the call falls within business hours (agent-timezone-aware; outside those hours, `AgentVoiceConfig.afterHoursBehavior` sends a voicemail-style message, transfers, or ends the call). It then creates a `VoiceSession` and conversation and speaks the configured (or default) greeting, opening a `<Gather>` for the caller's response. Each subsequent utterance is transcribed by Twilio, run through the unmodified `ChatService.sendMessage`, and the reply is spoken back — the loop continues until the agent ends the call, the caller is transferred to a human, the max call duration is reached, or repeated silence times out the call.

### Outbound calls

`OutboundCallSchedule` is a plain, database-backed job queue row — there is no separate job platform (no Quartz). `OutboundCallScheduler` is a lightweight `@Scheduled` poller that is a genuine no-op whenever `TelephonyProvider.isConfigured()` is false (the default in every test and in local development), so it never runs unless Voice is actually set up. "Call Now" (`POST .../voice/outbound/call-now`) schedules and immediately attempts a call in one step, sharing the exact same attempt path — and the exact same safeguards — as a due scheduled row.

**Outbound calling safeguards** (`OutboundCallPolicyService`, checked fresh on every attempt, scheduled or "Call Now"): a number on the organization's do-not-call list (`DoNotCallEntry`, opt-out recorded via the `record_do_not_call` tool from either Voice or WhatsApp) is never called; a number already mid-call is never called a second time concurrently; hourly/daily per-organization rate limits and a concurrent-call ceiling apply regardless of billing plan; and calls outside the configured quiet-hours window (evaluated in the target number's own timezone, safely falling back to UTC on an unparseable timezone rather than skipping the check) are refused. A policy violation marks the schedule `RETRY_PENDING` (with backoff) or `FAILED` once retries are exhausted — it never silently drops the row.

### Human handoff

An agent can end the call immediately for a human transfer (`transfer_to_human` tool, `<Dial>` to the organization's configured transfer number) or pause for a human approval exactly like any other channel's `REQUIRE_APPROVAL` tool call — since a live call can't be held indefinitely the way an async WhatsApp reply can, the webhook speaks a short "one moment" message and enters a bounded `<Pause>`/`<Redirect>` polling loop (≈3 seconds × up to 20 polls) against the same, unmodified `ApprovalRequestRepository` every other channel already uses; if a human hasn't acted by the time the loop's bound is reached, the caller hears a safe fallback message and the call ends gracefully. There is no second approval system.

### Call summaries

`VoiceUsageGuard`-independent, bounded, and **off by default** (`VOICE_CALL_SUMMARY_ENABLED`): when enabled and the call's transcript was retained, `VoiceCallSummaryService` sends the (length- and message-count-bounded) transcript through one extra `LlmUsageGuard`-routed LLM call asking for a short summary (intent, outcome, lead/appointment status, follow-up needed, next action) and stores only the final text — never the model's reasoning — on `VoiceSession.summary`. If transcript storage is disabled for an agent, no summary is generated either, since a summary is itself a compressed form of the same content the organization opted out of retaining.

### Voice-minute billing

Voice-minute usage is tracked entirely separately from LLM token usage — `VoiceUsageRecord` records each call's duration independently, and `VoicePlanUsageService` (in the `voice` package, not a new dependency of the existing `billing`-package `PlanLimitService`) compares the organization's current-UTC-month total against `PlanLimits.maxVoiceMinutesPerMonth` (`-1` = unlimited). This is a deliberate design decision: call duration and LLM tokens measure fundamentally different resources and are never conflated into one counter.

### Industry templates

`AgentTemplateCatalog` (`com.aiagent.platform.agent.template`) ships a small, static catalog of vertical starting points — `GENERIC`, `HEALTHCARE_RECEPTIONIST`, and `REAL_ESTATE_SALES` — each providing a suggested system prompt, default tools, default policies/workflow hints, and suggested voice defaults (greeting, business hours, after-hours behavior). This is deliberately **not** a template marketplace or a runtime fork: `GET /api/organizations/{organizationId}/agent-templates` is read-only, and picking a template only pre-fills the same agent-creation, tool-assignment, and voice-config forms a user could fill in by hand — there is no separate write path, and the voice engine itself contains zero vertical-specific logic. `HEALTHCARE_RECEPTIONIST`'s suggested system prompt explicitly forbids diagnosis/medical advice and requires escalating anything emergency-sounding to a human immediately.

### Security

- **Tenant isolation**: the connected phone number is globally unique (a real database constraint) and is the only thing `VoiceChannelRouter` trusts to resolve an organization — never anything spoken by the caller or present in request metadata otherwise.
- **Webhook signature verification**: every `/api/public/voice/*` endpoint verifies Twilio's `X-Twilio-Signature` (HMAC-SHA1 over the exact signed URL plus every POST body parameter) before trusting anything in the request; an invalid or missing signature is rejected with 400 before any processing.
- **Session/CallSid cross-checking**: a `/gather` webhook's `CallSid` is cross-checked against the session it claims to belong to — a mismatch (a forged or replayed request) is treated as an unknown session, never trusted regardless of that request's own valid signature.
- **No secrets in responses or logs**: `TWILIO_AUTH_TOKEN` is never logged or returned by any API response; call transcripts, provider auth headers, and raw audio are never written to application logs.
- **Privacy-by-default transcript handling**: `AgentVoiceConfig.transcriptStorageEnabled` (default on, configurable per agent) controls whether a call's conversation messages are retained after the call ends — when disabled, they are deleted the moment the call is finalized. The dashboard's call history only ever exposes a `transcriptAvailable` boolean, never transcript content.

### Local development

With no `TWILIO_*` variables set, the app boots normally; the Voice tab shows "Not connected" with a clear message that platform setup is required, and every other feature (web chat, the embeddable widget, WhatsApp, billing) is completely unaffected. Automated tests never call the real Twilio API — `TwilioApiClient` is mocked in every test that exercises the connection/webhook/outbound-calling flow.

## Real-Time Voice V2 (streaming, low-latency, barge-in)

An enhancement of Voice V1 above, not a second voice system — the SAME `VoiceSession`, `VoiceChatService`, `ChatService`/`AgentRuntime`, tools, memory, RAG, approval, calendar, CRM, and email integrations are reused unchanged. What changes is *how audio moves*: V1 answers each turn with TwiML `<Gather>`/`<Say>` (Twilio does its own speech recognition and text-to-speech, one full round trip per turn); V2 hands the live call to a bidirectional Twilio Media Stream and streams audio in both directions over a WebSocket, enabling natural interruption ("barge-in") and lower turn-taking latency. **Off by default** — every existing call, test, and local dev setup keeps using V1 exactly as before unless explicitly enabled and fully configured.

### Architecture

```
Phone → Twilio Media Stream (WebSocket) → RealtimeMediaStreamHandler (Twilio wire protocol only)
      → RealtimeVoiceOrchestrator (turn-taking, barge-in, stale-turn protection)
          ├─ StreamingSpeechToTextProvider (Deepgram)
          ├─ VoiceChatService → ChatService → AgentRuntime (memory/RAG/tools/approval — UNCHANGED)
          └─ StreamingTextToSpeechProvider (ElevenLabs)
      → Twilio Media Stream → Caller
```

`RealtimeMediaStreamHandler` is the only class that understands Twilio's Media Stream JSON — mirrors `VoiceWebhookController`'s "thin, provider-specific, zero business logic" role. Everything above it (`RealtimeVoiceOrchestrator`, the streaming STT/TTS provider interfaces) only ever sees a provider-neutral `AudioFrame` and `RealtimeAudioTransport` — never a Twilio-specific payload. Reasoning is delegated entirely to the unmodified `VoiceChatService#handleTurn`; the realtime layer only ever decides *when* to call it and *what to do* with the result (speak it, wait for approval, transfer, or end the call) — it never touches memory, RAG, tools, or approval logic directly.

### Audio codec

Audio is kept in Twilio's own native telephony codec — 8kHz, 8-bit mu-law (G.711 PCMU) — end to end: Deepgram is asked to decode `encoding=mulaw&sample_rate=8000` directly, and ElevenLabs is asked to synthesize `output_format=ulaw_8000` directly, so no transcoding step exists anywhere in the pipeline.

### Turn-taking state machine

`RealtimeSessionContext` holds one call's authoritative state (`IDLE → LISTENING → THINKING → SPEAKING → …`, plus `INTERRUPTED`, `TOOL_EXECUTING`, `WAITING_APPROVAL`, `ENDING`, `ENDED`, `FAILED`) — a fixed transition graph (`RealtimeStateMachine`) rejects any illegal transition safely (returns `false`, never throws). This state is deliberately kept in memory only, for the lifetime of one WebSocket connection — a coarse snapshot is occasionally persisted onto `VoiceSession` for observability/recovery, but is never the source of truth.

### Barge-in and stale-turn protection

Every finalized utterance (and every detected interruption) bumps a strictly-increasing per-call turn counter (`RealtimeSessionContext#beginNewTurn`). When the caller starts speaking while the agent is mid-`SPEAKING`, the orchestrator immediately (1) cancels the active TTS session, (2) tells Twilio to discard any audio it has buffered but not yet played (`clear`), and (3) bumps the turn counter. Every asynchronous unit of work — an in-flight `ChatService` call, a queued TTS audio chunk — checks `isCurrentTurn(...)` before it is allowed to affect the session, so a turn the caller has since interrupted can never resurface and "win" over a newer one, even if it finishes computing afterward.

### Streaming providers

- **STT**: `DeepgramStreamingSttProvider` — a real WebSocket client (JDK's built-in `HttpClient`, no new dependency) against Deepgram's streaming `listen` API, delivering partial transcripts as the caller is still speaking and a final transcript once they stop. Only a **final** transcript is ever allowed to trigger a tool call or any other side-effecting action.
- **TTS**: `ElevenLabsStreamingTtsProvider` — a real WebSocket client against ElevenLabs' `stream-input` API, synthesizing audio incrementally as text chunks (aligned to sentence boundaries by `SpokenTextChunker`) are sent, rather than waiting for a full response.
- **LLM streaming**: `StreamingLlmProvider` / `AnthropicStreamingLlmProvider` (real Anthropic SSE streaming, parsed by hand off the JDK `HttpClient`) exists as a genuine, independently-tested component with its own `LlmUsageGuard`-integrated accounting (`reserveForStreamingCompletion`/`finalizeStreamingCompletion`) — **it is not wired into the live per-turn voice path in this phase**. Reasoning still goes through the unmodified, non-streaming `ChatService#sendMessage`, which is the only path that safely combines streaming with this application's existing tool-calling/approval/memory/RAG loop today; token-level LLM streaming inside that loop (detecting a tool call starting mid-stream and falling back cleanly) is a named follow-up, not shipped half-verified.

None of these providers are required to start the app — each has its own `isConfigured()` gate, exactly like every other optional integration in this codebase.

### Safe fallback to Voice V1

`RealtimeVoiceAvailability` is the single source of truth for "is Real-Time Voice V2 usable right now": `app.voice.realtime.enabled` AND Twilio AND streaming STT AND streaming TTS must ALL be configured. `VoiceWebhookService` checks this on every inbound/outbound call and returns TwiML `<Connect><Stream>` only when true — otherwise every call transparently gets V1's `<Gather>`/`<Say>` flow, unchanged. The dashboard's Voice tab shows a "Real-time streaming" vs. "Standard" badge reflecting this same check.

### Human handoff, approval, and outbound calls in realtime

A `transfer_to_human` tool call speaks a short message then calls the SAME `TelephonyProvider#transferCall` V1 uses (a Twilio REST API call that redirects the live call's TwiML, which works even mid-`<Connect><Stream>`) — no second transfer mechanism. A `REQUIRE_APPROVAL` pause uses the SAME `ApprovalRequestRepository`/`ApprovalService` as every other channel, polled on a bounded schedule (~3s × up to 20 polls) while the live call stays connected. Outbound realtime calls reuse every V1 safeguard unchanged (quiet hours, do-not-call, rate limits, concurrency limits, retry limits) — only the answered-call media path differs.

### Security

- **Handshake signature verification**: the WebSocket upgrade request itself is verified against Twilio's `X-Twilio-Signature` (`TwilioMediaStreamHandshakeInterceptor`) before any connection is accepted.
- **Stream-token trust anchor**: a random token is minted per realtime call and handed to Twilio only inside the TwiML `<Stream>` verb's own `<Parameter>` — the WebSocket's `start` event must present this exact token, matched against a real `VoiceSession` row, before anything else on the connection is trusted. A `CallSid` that doesn't match that session is treated as forged, regardless of a valid handshake signature.
- **No secrets/transcripts in logs**: `DEEPGRAM_API_KEY`/`ELEVENLABS_API_KEY` are never logged; raw audio and full transcripts are never written to application logs.

### Environment variables

None of these are required to start the app on any profile.

| Variable | Purpose |
|---|---|
| `VOICE_REALTIME_ENABLED` | Master switch (`app.voice.realtime.enabled`) — even when true, Twilio + STT + TTS must all still be independently configured for realtime to actually activate. |
| `DEEPGRAM_API_KEY` | Enables `DeepgramStreamingSttProvider`. |
| `ELEVENLABS_API_KEY` | Enables `ElevenLabsStreamingTtsProvider`. |
| `DEEPGRAM_BASE_URL`, `ELEVENLABS_BASE_URL` | Provider WebSocket base URLs — sensible defaults, rarely need overriding. |

### Local development and testing

With `VOICE_REALTIME_ENABLED` unset (or no Deepgram/ElevenLabs keys), every call uses V1's flow exactly as before — verified by booting the app with zero realtime credentials and confirming `voice.realtimeVoiceAvailable` is `false` and a WebSocket handshake attempt against `/api/public/voice/media-stream` is safely rejected (403) rather than crashing. Automated tests never open a real socket to Twilio, Deepgram, or ElevenLabs — `RealtimeVoiceOrchestratorTest` drives the full barge-in/stale-turn/outcome-dispatch logic against mocked provider interfaces, and each streaming adapter's wire-format parsing (`parseTranscriptEvent`/`parseAudioEvent`/`parseEvent`) is unit-tested directly against literal JSON/SSE payloads with no connection opened at all.

## Real-Time Voice V3 (streaming LLM generation)

Completes the real-time voice architecture by wiring streaming LLM generation into the live turn loop on top of V2's streaming audio — an enhancement, not a second voice/agent/tool system. Reasoning, memory, RAG, tools, and approval all still go through the exact same authoritative components every other channel uses.

### K2 vs. K3, precisely

| | Voice V2 (audio streams) | Voice V3 (audio + LLM stream) |
|---|---|---|
| Turn-taking, barge-in, transport | Streaming (Twilio Media Stream) | Same, unchanged |
| Reasoning | Non-streaming `ChatService`/`AgentRuntime` call, once per turn | Streaming `RealtimeAgentTurn`, tokens spoken as they arrive |
| Tool calls | Executed after the full LLM response returns | Assembled and executed mid-stream, then the LLM continues streaming |
| Enabled by | `VOICE_REALTIME_ENABLED` | `VOICE_REALTIME_ENABLED` **and** `VOICE_REALTIME_LLM_STREAMING_ENABLED` |

Both flags are independent and server-side authoritative (see `RealtimeVoiceAvailability`) — an operator can run streaming audio without streaming LLM generation (staged rollout), and turning `VOICE_REALTIME_LLM_STREAMING_ENABLED` back off is an instant, safe rollback to K2 behavior with no code change.

### Streaming LLM integration

`RealtimeAgentTurn` (`com.aiagent.platform.voice.realtime`) is the streaming counterpart of `ChatService#sendMessage` + `AgentRuntime#execute` — used only by realtime voice. It resolves a `StreamingLlmProvider` for the agent's configured LLM provider (currently Anthropic only — see `StreamingLlmProvider`'s Javadoc) and runs one or more streaming rounds:

```
STT final transcript → RealtimeAgentTurn → StreamingLlmProvider
    ├─ text deltas   → IncrementalSpokenTextChunker → spoken immediately (no waiting for the full reply)
    └─ tool call     → StreamingToolCallAssembler → ToolCallResolver (SAME ToolExecutor/ToolPolicyEngine
                        every other channel uses) → tool result appended → next streaming round
```

`ToolCallResolver` (extracted from `AgentRuntime`, which now delegates to it) is the shared mechanism that makes this possible without a second tool-execution/policy implementation — both the non-streaming loop and `RealtimeAgentTurn` resolve every tool call through the identical code path.

### Mid-stream tool-call assembly

A tool call can arrive across many small deltas. `StreamingToolCallAssembler` accumulates each block's arguments by index (never by assuming order) and only exposes a `ToolCall` once the provider signals that block is complete — a tool is never executed from speculative, partial JSON. Malformed or oversized (>20,000 characters) arguments are reported as a safe tool-failure result the model can react to, never passed to `ToolExecutor`. Anthropic's protocol still requires every tool call to be echoed back to the model alongside its result, so even a malformed call gets a synthetic placeholder echoed back — it is echoed, never executed.

### Multi-round streaming

One user utterance can involve several LLM ↔ tool round trips (bounded by the same `app.tools.max-loop-iterations`/`app.tools.max-tool-calls-per-request` limits the non-streaming loop already enforces). Each round is independently reserved/finalized against `LlmUsageGuard` — tool execution itself never consumes LLM quota.

### Barge-in and cancellation

Interrupting the caller while the agent is speaking OR still generating cancels both the active TTS session and the active `StreamingLlmProvider` connection (`RealtimeSessionContext#getActiveLlmStream`), clears Twilio's buffered outbound audio, and bumps the turn version — exactly like V2's barge-in, now also covering live LLM generation. If a tool is already executing when a barge-in happens, it is allowed to finish for real (its side effect is never rolled back) and its result is simply never spoken or persisted once the turn is stale — see `RealtimeAgentTurn`'s "do not blindly roll back something that already executed" handling. A cancelled streaming generation reports a distinct `CANCELED` usage status (not `FAILURE`) so billing/observability can tell an intentional interruption apart from a real provider error.

### Human approval during streaming

A tool call that requires approval pauses the streaming turn and creates the exact same `ApprovalRequest` `ChatService` would (via the unmodified `ApprovalService#createApprovalRequest`) — no second approval mechanism. If the call is still live, `RealtimeVoiceOrchestrator` polls on the same bounded schedule V2 already used, and once resolved speaks the REAL resumed answer (the latest persisted assistant message — the actual non-streaming `AgentRuntime#resume`/`ApprovalService#approve` result), never a generic placeholder. Approval resumption itself intentionally stays on the non-streaming path regardless of the calling channel: once a human is in the loop, the interaction is already bounded by human response time, so sub-second LLM streaming latency has no perceptible benefit there.

### Conversation persistence

Nothing is persisted until a whole turn concludes — mirrors `ChatService`'s existing "nothing written on a hard failure" semantics. On a completed turn, the user message and the full accumulated assistant text (including any preamble spoken before a tool call) are saved to the same `ConversationMessage` table every channel uses; on an approval pause, only the user message is (the assistant reply follows once/if it resolves). Tool-call/tool-result turns remain ephemeral — never persisted — identically to `AgentRuntime`'s own long-standing behavior. No separate realtime transcript table exists.

### Fallback behavior

`RealtimeAgentTurn` reports `FALLBACK_REQUIRED` (safe to retry the entire turn through the unmodified, non-streaming `VoiceChatService#handleTurn`) when no streaming provider is registered for the agent's configured LLM provider, or its very first round fails before anything was produced. If a later round fails after some output was already spoken, the turn ends gracefully with a safe fallback message instead of re-generating from scratch (which could contradict what the caller already heard) — the caller is never left in silence.

### Security

Every stale-turn/stale-callback check from V2 continues to apply to streaming LLM output, tool-call deltas, and tool results — see `RealtimeAgentTurn`'s `isCurrentTurn` checks before each round, before each tool execution, and after each tool execution returns. Trusted execution context (`ToolExecutionContext`) is still built exclusively from server-resolved `organizationId`/`agentId`/`conversationId` — never from spoken content or anything the model claims.

### Environment variables

| Variable | Purpose |
|---|---|
| `VOICE_REALTIME_LLM_STREAMING_ENABLED` | Second, independent switch (`app.voice.realtime.llm-streaming-enabled`) — requires `VOICE_REALTIME_ENABLED` to also be true. |

### Testing

`RealtimeAgentTurnTest` drives the full streaming turn loop (text-only, single/multiple tool calls, malformed tool calls, approval pause, transfer, quota exhaustion, mid-tool-execution barge-in, multi-round continuation, RAG/memory context inclusion) against a scripted in-process fake `StreamingLlmProvider` — no real provider call. `AnthropicStreamingLlmProviderIntegrationTest` exercises the real HTTP/SSE parsing path against a local JDK `HttpServer` emitting literal Anthropic-shaped SSE payloads (including a genuine cancellation-mid-stream scenario). `StreamingToolCallAssemblerTest` and `IncrementalSpokenTextChunkerTest` cover their respective pure logic directly.

### OpenAI streaming

`OpenAiStreamingLlmProvider` is a second, independent `StreamingLlmProvider` adapter (alongside Anthropic's) — an agent configured with `provider: OPENAI` automatically gets the streaming voice path too, with zero additional routing code: `RealtimeAgentTurn` already resolves whichever registered provider matches the agent's own configured LLM provider. The existing non-streaming `OpenAiLlmProvider` (used by every other channel) is completely untouched.

OpenAI's streaming wire shape is meaningfully different from Anthropic's, and `OpenAiStreamingLlmProvider` handles this itself rather than forcing a shared abstraction that doesn't fit either provider:

- Every line is a bare `data: <json>` payload (no named SSE `event:` lines); the stream ends with a literal `data: [DONE]` line, not a distinct event type. A stream that closes without ever sending `[DONE]` is treated as an error, never a silent success.
- A tool call's `id`/`function.name` appear only on the FIRST delta for that `tool_calls[].index`; there is no per-call "this one is done" signal (unlike Anthropic's `content_block_stop`) — every started index is completed together, once, when `finish_reason` arrives.
- Usage is only present in the stream when the request opts in via `stream_options.include_usage` — this adapter always sets it, so a streamed OpenAI call never silently reports zero tokens.

Tested identically to the Anthropic adapter: `OpenAiStreamingLlmProviderTest` (pure chunk-parsing, including multi-signal chunks and the `[DONE]` marker) and `OpenAiStreamingLlmProviderIntegrationTest` (a real HTTP/SSE round trip against a local JDK `HttpServer`, including multi-index concurrent tool calls, a truncated-stream-without-`[DONE]` error case, and cancellation).

## Voice Production Readiness (staging validation)

This phase's own explicit, non-negotiable rule: **a mocked test is never reported as real-provider validation.** Every claim below is honestly scoped to what was actually exercised.

### What "production-validated" requires

The full path — a real phone call, through real Twilio Media Streams, real Deepgram STT, real streaming Anthropic/OpenAI, real ElevenLabs TTS, hitting a real Google Calendar/HubSpot/SMTP — can only be validated with real, live credentials for every provider in that chain. **This repository, as configured in this environment, has zero real credentials for any of Twilio, Deepgram, ElevenLabs, Anthropic, OpenAI, Google Calendar, HubSpot, or SMTP.** Every "real provider staging" checklist item below is therefore **UNVERIFIED** here, exactly as this phase's own instructions require when credentials are missing — never faked, never inferred from mocked test success.

What **is** genuinely verified in this environment: the full automated test suite (unit + component + local HTTP/SSE integration tests, all against deterministic fakes/local servers, never a real provider), and a local running-application boot with zero credentials confirming safe fallback behavior at every layer (Voice tab reports "Standard", a WebSocket handshake attempt is rejected, health stays up, unrelated features are unaffected).

### Real provider staging setup (for an operator who DOES have credentials)

| Provider | What to configure | How to verify it's live |
|---|---|---|
| **Twilio** | `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_WEBHOOK_BASE_URL`, a Voice-capable number configured per the [Voice Workforce Platform](#voice-workforce-platform) section above | Place a real inbound call to the connected number; confirm `voice.realtimeVoiceAvailable` flips to `true` in `GET .../voice` once `VOICE_REALTIME_ENABLED=true` and Deepgram/ElevenLabs are also configured |
| **Deepgram** | `DEEPGRAM_API_KEY` (`VOICE_REALTIME_ENABLED=true`) | Speak during a real call and confirm the transcript-driven reply is contextually correct (proves real recognition, not an echo) |
| **ElevenLabs** | `ELEVENLABS_API_KEY` | Listen for natural (non-robotic) synthesized speech on a real call |
| **Anthropic streaming** | `ANTHROPIC_API_KEY`, agent `provider: ANTHROPIC`, `VOICE_REALTIME_LLM_STREAMING_ENABLED=true` | Confirm `voice.llmStreamingAvailable` is `true`; listen for the reply beginning before a long response has fully finished generating |
| **OpenAI streaming** | `OPENAI_API_KEY`, agent `provider: OPENAI`, `VOICE_REALTIME_LLM_STREAMING_ENABLED=true` | Same as above, with an OpenAI-configured agent |
| **Google Calendar** | Per the [Google Calendar Integration](#google-calendar-integration) section | A real `check_availability`/`book_appointment` call during a live voice call creates a real calendar event |
| **HubSpot** | Per the [CRM + Email Integrations](#crm--email-integrations) section | A real `capture_lead` call during a live voice call creates a real HubSpot contact |
| **SMTP** | Per the existing email configuration | A real `send_email` call (through the existing approval gate if configured) delivers to a real staging mailbox — never a production customer address |

### Staging checklist (run once real credentials exist)

Inbound call, barge-in, a real tool call (availability check → booking), human approval (both approve and reject), outbound "Call Now", at least one failure-injection per provider (kill the connection, force a 401/429/5xx), and a controlled multi-call concurrency test (a handful of simultaneous calls, watching for cross-talk or thread growth) — see this phase's own numbered validation list for the full detail. **None of these were run against real providers in this delivery** — the checklist exists so a future session or operator with real credentials can execute and record actual results.

### Fallback modes (all verified against a locally-running app with zero credentials)

| `VOICE_REALTIME_ENABLED` | `VOICE_REALTIME_LLM_STREAMING_ENABLED` | Behavior |
|---|---|---|
| `false` | (ignored) | Voice V1 — TwiML `<Gather>`/`<Say>` |
| `true`, but Twilio/Deepgram/ElevenLabs not all configured | (ignored) | Voice V1 (automatic, safe) |
| `true` and fully configured | `false` | V2 — streaming audio, non-streaming reasoning |
| `true` and fully configured | `true`, but no streaming provider for the agent's LLM provider | V2 (automatic per-turn fallback via `RealtimeAgentTurnResult.FALLBACK_REQUIRED`) |
| `true` and fully configured | `true` and a matching streaming provider exists | Full V3 — streaming audio + streaming LLM |

Every row above is a pure configuration/environment-variable change — no redeploy or code change is needed to move between them.

### Latency and concurrency

No real-provider latency numbers are reported here — doing so without an actual network call to Twilio/Deepgram/ElevenLabs/Anthropic/OpenAI would be a fabricated number, which this phase explicitly forbids. `RealtimeVoiceConcurrencyTest` validates 25 simultaneous MOCKED sessions complete independently with no cross-talk using the same bounded virtual-thread executor production uses — a structural concurrency-safety check, not a real-network load test.

### Cost control (for when real credentials are added)

- Use provider staging/test accounts, never production billing accounts, for any of this validation.
- Keep test calls short (a few conversational turns) and outbound test batches to a small, fixed number of controlled staging phone numbers.
- `OutboundCallPolicyService`'s existing rate limits/quiet hours/do-not-call/duplicate-prevention apply unchanged and should be left enabled, not bypassed, during staging.
- Stop immediately if any call/tool-loop appears to repeat unexpectedly — this codebase's existing `app.tools.max-loop-iterations`/`max-tool-calls-per-request` bounds are a backstop, not a substitute for watching what's actually happening.

### Production readiness checklist

- [ ] Real credentials configured for every provider you intend to use in production (partial is fine — e.g. Twilio + Deepgram + ElevenLabs + Anthropic, without OpenAI, if only Anthropic-configured agents use voice).
- [ ] Staging checklist above executed at least once against real providers, with actual results recorded (not this document's placeholders).
- [ ] `VOICE_REALTIME_ENABLED`/`VOICE_REALTIME_LLM_STREAMING_ENABLED` deliberately set per environment (both `false` is always a safe starting point).
- [ ] Outbound safeguards reviewed for the target market (quiet hours window, rate limits) — defaults are conservative but not necessarily correct for every organization.
- [ ] Call summary (`VOICE_CALL_SUMMARY_ENABLED`) decision made deliberately — off is the safe default.
- [ ] Logs spot-checked for the absence of API keys/tokens/raw audio/full transcripts (see each provider section's own "no secrets in logs" notes).

## Agent Evaluation + Trace/Replay Platform

Observability and regression-testing for every agent run, built by OBSERVING the existing `AgentRuntime`/`ChatService`/`ApprovalService` pipeline — never a second execution engine, and never a change to any existing business behavior. One shared `AgentTrace`/`AgentTraceStep` model covers every channel (Website, WhatsApp, Voice, direct API); channel is metadata (`AgentTrace.channel`), never a separate table or class.

### Trace architecture

- `TraceRecorder` (the only class that writes `AgentTrace`/`AgentTraceStep` rows) is injected into exactly three places: `ChatService` (Website/WhatsApp/Voice-fallback — the single channel-neutral entry point), `ApprovalService` (links a paused trace to the approval that caused the pause, and appends/finalizes it once a human decision resumes the loop), and `RealtimeVoiceOrchestrator` (K3's separate streaming voice path, at turn granularity).
- `AgentRuntime` itself never depends on tracing — it builds a plain, dependency-free `List<TraceStepRecord>` (one entry per LLM round-trip, one entry per resolved tool call) as a side effect of its existing loop, returned on the already-existing `AgentRuntimeResult`. `TraceRecorder` converts these into persisted rows; `AgentRuntime`/`ToolCallResolver` have zero knowledge that tracing exists.
- **Never breaks the customer-facing response:** every `TraceRecorder` method wraps its own short transaction in a try/catch that logs and swallows any failure — a broken trace store degrades observability, never a customer's chat/voice/WhatsApp reply. See `TraceRecorderFailureToleranceTest`.
- **Tenant isolation:** every trace/step read goes through `findByIdAndOrganizationId` (never plain `findById`) — a trace id alone is never sufficient authorization. See `TraceService`.
- **Redaction:** `TraceRedactor` is the one shared utility applied to every step's `inputSummary`/`outputSummary`/`errorMessage` before persistence — covers `authorization`, `apiKey`/`api_key`, `token`, `password`, `secret`, `clientSecret`, `refreshToken`, `accessToken`, plus the pre-existing approval-system fragment set. Full tool arguments/results are never stored verbatim beyond a 1000-character, already-redacted summary.
- **Cost:** `AgentTrace.estimatedCostUsd`/`costEstimated` are derived from the SAME `LlmPricingService` every other cost figure in this codebase uses, applied to `LLM_CALL` steps at finalize time — never a second accounting system. Today `UnknownLlmPricingService` always returns "unknown," so cost shows as `null`/`costEstimated=false` until real pricing data is added — never a fabricated number.
- **Retention:** `app.trace.retention-days` (default 90, `<= 0` disables cleanup) — a daily `@Scheduled` job (`TraceRetentionService`) deletes `agent_traces` rows older than the cutoff; `agent_trace_steps` cascade via the DB foreign key. Postgres-only, no new infrastructure.
- **Step types** (`TraceStepType`): `REQUEST`, `MEMORY_RETRIEVAL`, `RAG_RETRIEVAL`, `LLM_CALL`, `TOOL_CALL` (one row per call, carrying both the call and its result — never a separate `TOOL_RESULT` row), `APPROVAL`, `FINAL_RESPONSE`, `ERROR`.
- **Known scope trim:** voice traces (via `RealtimeVoiceOrchestrator`) currently record turn-level granularity (one `REQUEST` + one `FINAL_RESPONSE`/error), not the per-round `LLM_CALL`/`TOOL_CALL` detail Website/WhatsApp traces get — `RealtimeAgentTurn`'s streaming state machine was deliberately left unmodified to avoid regression risk to the K3 barge-in/stale-turn logic. A natural follow-up, not required for this phase's "one shared model, every channel produces a trace" requirement.

### Evaluation Lab

`EvaluationDataset` (per-agent, named) → `EvaluationCase` (one input message + optional deterministic assertions: expected/forbidden tool, expected/forbidden answer substrings, max latency/tokens/cost, whether approval is required) → `EvaluationRun` (one execution of every enabled case) → `EvaluationResult` (`PASS`/`FAIL`/`ERROR` with an optional 0-100 score, linked to the `AgentTrace` that case produced).

- **Runs through the REAL runtime:** `EvaluationRunner` calls the exact same `ChatService.sendMessage(agentId, null, input, dryRun=true)` every real customer message uses — memory, RAG, tools, policy, the LLM, quota, and rate limits are all genuinely exercised. An evaluation that bypassed the real runtime would not be trustworthy.
- **No real external side effects (hard requirement):** `ToolExecutionContext.dryRun()` is threaded additively through `ChatService`/`AgentRuntime`/`ToolCallResolver` (new overloads; every existing 3-arg/5-arg caller is untouched and still defaults to `false`). Exactly four tools check it and return a clearly-`"simulated": true` result instead of performing the real action: `book_appointment` (no real Calendar write), `send_email` (no real SMTP send), `add_crm_note` and `capture_lead` (no real CRM write/local lead pollution). `SaveMemoryTool`/`ForgetMemoryTool`/`RecordDoNotCallTool`/`TransferToHumanTool` are deliberately NOT guarded — internal-only, reversible, or harmless with no live call in an evaluation context.
- **Deterministic scoring only** (`EvaluationScorer`) — no LLM-as-judge in this phase, per the spec's own "do not rely only on an LLM judge" requirement; every check is a plain, reproducible comparison against the case's linked trace data. LLM-as-judge scoring is a natural, explicitly-deferred future extension.
- **Trace link:** every case execution produces its own `AgentTrace` (`executionType=EVALUATION`); `EvaluationResult.traceId` lets the UI jump straight from a failed result to the full execution timeline.

### Replay

`POST .../traces/{traceId}/replay` re-executes a trace's original request through the same real runtime, always in `dryRun=true` mode (`executionType=EVALUATION`, a brand-new conversation and trace — the original trace is never mutated). This is what makes it safe to replay a trace that originally booked an appointment or sent an email without repeating that side effect. There is no privileged "real execution" replay mode in this delivery — every replay is a dry run.

### Permissions

Three organization-scoped permissions, checked via the existing `OrganizationMembershipService.requirePermission` (never `@PreAuthorize`): `TRACE_VIEW`, `EVALUATION_VIEW` (granted to OWNER/ADMIN/MEMBER/VIEWER — read-only for VIEWER), `EVALUATION_MANAGE` (create datasets/cases, start a run — granted to OWNER/ADMIN/MEMBER, not VIEWER, matching `APPROVAL_MANAGE`'s precedent for "a meaningfully different authority than viewing").

### API surface

`GET/POST .../traces`, `GET .../traces/{traceId}`, `POST .../traces/{traceId}/replay`, `GET/POST .../evaluations/datasets`, `GET .../evaluations/datasets/{datasetId}`, `GET/POST .../evaluations/datasets/{datasetId}/cases`, `POST .../evaluations/datasets/{datasetId}/run`, `GET .../evaluations/datasets/{datasetId}/runs`, `GET .../evaluations/runs/{runId}`, `GET .../evaluations/runs/{runId}/results`.

### Dashboard

"Traces" (execution timeline: request/memory/RAG/LLM/tool/final-response rows with durations, token counts, and estimated cost, plus a "Replay (dry run)" action) and "Evaluations" (Datasets → Cases → Run → Results → "View trace" on a failed case) — plain admin tables, deliberately not a premium visual redesign.

## Guardrails + Policy Expansion

A centralized, provider/channel-neutral governance layer controlling what every agent can say, do, access, send, spend, escalate, approve, remember, and execute -- built by OBSERVING and INTEGRATING WITH the existing `AgentRuntime`/`ToolPolicyEngine`/`ApprovalService`/`LlmUsageGuard` pipeline, never a second copy of any of them.

### Architecture

```
User Request -> AgentRuntime -> GuardrailEngine -> AgentRuntime/Tools/Approval/Providers (unchanged)
                                    |-- evaluateInput      (before the LLM is ever called)
                                    |-- evaluateOutput     (after a completed response, before it is persisted/sent)
                                    |-- evaluateToolExecution (before a tool executes, combined with ToolPolicyEngine)
                                    `-- evaluateMemoryWrite   (before SaveMemoryTool persists a fact)
```

`GuardrailEngine` (new, `com.aiagent.platform.guardrail`) is deterministic and side-effect-free -- it only ever returns a `PolicyDecision` (`ALLOW`/`DENY`/`REQUIRE_APPROVAL`/`ESCALATE`/`REDACT`/`BLOCK_AND_RESPOND`); the calling code (`ChatService`, `ToolCallResolver`, `ApprovalService`, `RealtimeVoiceOrchestrator`, `SaveMemoryTool`) is what actually enforces it.

### Precedence

`GuardrailPolicyResolver` merges platform defaults (`app.guardrails.*`) + the organization's configured policy + the agent's configured overrides into one `EffectiveGuardrailPolicy` before any check runs:
- **List-shaped restrictions** (blocked/escalation topics, forbidden output phrases, blocked email domains) **UNION across every level** -- a restriction added anywhere can never be removed by a more specific level.
- **Scalar settings** (PII action, max response length, business hours, etc.) use the most specific configured value: agent overrides organization overrides the platform default.
- Separately, a **decision-combining rule** always resolves toward the stricter outcome: a tool's own `AUTO_EXECUTE` is overridden to `DENY`/`REQUIRE_APPROVAL` by a stricter guardrail decision (`ToolCallResolver#combineWithGuardrail`); a guardrail can never loosen a tool's own `DENY`. The model is never consulted for, and can never influence, any guardrail decision.

### Input guardrails + prompt injection

Blocked topics -> a safe decline, never calling the LLM. Escalation topics -> take priority over blocked topics and route through the EXISTING human-handoff mechanism (voice: `PendingTransferRegistry`/`TelephonyProvider#transferCall`, exactly as if the model itself had called `transfer_to_human`; every other channel: a safe "a team member will help" response). A small, deliberately conservative set of prompt-injection phrasing patterns (e.g. "ignore all previous instructions") is flagged (`app.guardrails.default-prompt-injection-action`, default: flag only, configurable to escalate/block) -- the REAL protection remains architectural: RAG content, memory, and tool results are already treated purely as data (see `ToolExecutionContext`'s Javadoc); nothing in this codebase's prompt construction or tool-authorization path can be redefined by anything the user, retrieved knowledge, or a tool result says.

### Output guardrails + PII

After a completed LLM response, before it is persisted/returned/spoken: forbidden phrases (org-configured, e.g. "guaranteed returns") replace the WHOLE response with a safe answer (never a partial LLM-free rewrite); PII (email, phone, credit-card-shaped, SSN-shaped, secret/API-key-shaped patterns -- see `PiiRedactor`) is redacted, blocked, or escalated per the organization's configured `piiAction`; a configured max length truncates; a configured disclaimer is appended if missing. **PII detection is deterministic pattern matching, not perfect** -- documented false-negative gaps (e.g. phone numbers with no separators) trade fewer false positives for imperfect coverage; never relies on frontend masking.

### Tool/action guardrails

Integrates with (never replaces) `ToolPolicyEngine`'s existing `AUTO_EXECUTE`/`REQUIRE_APPROVAL`/`DENY`: `send_email` gains blocked-recipient-domain and email-body-PII checks; `book_appointment` gains a business-hours window check; `transfer_to_human` gains an enabled/allowed-hours check; an organization-wide `requireApprovalForAllTools` blanket switch overrides every tool's own policy toward stricter. **Re-validated again at approval-execution time** (`ApprovalService#revalidateTool`) -- a policy edited after an approval was created is caught before the action actually runs, never the stale snapshot from when the approval was paused.

### Spend/cost, token/response limits

Deliberately NOT duplicated here -- `LlmUsageGuard`/`OrganizationLlmQuota` (Phase I) remain the sole spend/quota authority; a guardrail decision can pause or deny a request but can never bypass or increase what `LlmUsageGuard` already enforces. Max response length is the one new limit this phase adds (output guardrail, above); memory/RAG/conversation-history/tool-result size limits are unchanged from their existing phases.

### Business hours

One reusable, explicit-timezone (`ZoneId`, never the server's local time) window, configured per organization (`businessHoursEnabled`/`Start`/`End`/`Timezone`), applied to `book_appointment` and `transfer_to_human`. Voice's existing `OutboundCallPolicyService` (do-not-call, quiet hours, hourly/daily/concurrent call limits) is intentionally left as its own already-centralized, already-tested single choke point in this phase -- not re-wired to the new per-organization business-hours config, to avoid regression risk to its existing behavior; a documented future integration point.

### Channels

One `GuardrailEngine`, no per-channel policy engine. Website, WhatsApp, and Voice's non-streaming fallback all funnel through `ChatService#sendMessage` -- guardrails are enforced there ONCE, for every one of those channels simultaneously. Voice's full streaming path (`RealtimeVoiceOrchestrator`) has its own equivalent input-guardrail check at turn start (it bypasses `ChatService` entirely for streaming reasoning -- see the Real-Time Voice V3 section above), reusing the exact same `GuardrailEngine`. Evaluation and Replay (Phase L) call `ChatService#sendMessage(..., dryRun=true)` -- the identical code path -- so guardrails apply identically there, with zero special-casing.

### Memory guardrails

`SaveMemoryTool` checks `GuardrailEngine#evaluateMemoryWrite` before persisting -- a value that looks like a secret/credential/API key is never durably remembered, regardless of how the request was phrased. Memory remains trusted only as contextual data, never security/authorization context (unchanged from its own phase).

### Evaluation + trace + replay integration

Deterministic guardrail-triggered evaluation cases are supported by `EvaluationCase`'s EXISTING fields (`forbidTool`, `forbiddenAnswerHints`, `requireApproval`) -- no changes to `EvaluationScorer`'s schema were needed; a case asserting "this tool must never be called" or "this response must never contain X" already exercises whatever guardrail produced that outcome. Every guardrail decision worth surfacing appears in the trace as a `GUARDRAIL` step (`TraceStepType.GUARDRAIL`) -- a policy reason code and a safe summary, never raw policy configuration or secret content; a trace-persistence failure never breaks the customer-facing response (unchanged `TraceRecorder` guarantee). Replaying a trace re-executes through the real runtime in dry-run mode -- if the organization's policy changed since the original run, the replay's own trace shows the new outcome (e.g. an originally-approved `send_email` now showing `DENY` with a `blocked_email_domain` guardrail step), never the stale original decision.

### Configuration + RBAC

`OrganizationGuardrailPolicy` (org-wide, lazily created on first write, mirroring `OrganizationBilling`'s pattern) and `AgentGuardrailPolicy` (a deliberately trimmed set of per-agent overrides -- topics, PII action, max response length, approval-for-all-tools, transfer-enabled). Two new permissions, checked via the existing `OrganizationMembershipService.requirePermission` (never `@PreAuthorize`): `GUARDRAIL_VIEW` (OWNER/ADMIN/MEMBER/VIEWER) and `GUARDRAIL_MANAGE` (OWNER/ADMIN only -- deliberately narrower than `AGENT_MANAGE`, since guardrail configuration controls safety-critical behavior). `GET`/`PUT /api/organizations/{id}/guardrails` and `.../guardrails/agents/{agentId}`; reading with no configured row reflects platform defaults, never 404s.

### Frontend

Organization Settings -> "Guardrails" tab (Safety, Privacy, Actions, Communication, Business Hours) and each agent's own "Guardrails" tab (a trimmed override set) -- plain language throughout (e.g. "Do not allow this action" rather than `DENY_TOOL_EXECUTION`, "Hand off to a human" rather than `ESCALATE`), no premium visual redesign. The backend remains authoritative; the frontend never itself enforces anything.

### Known V1 limitations (documented honestly)

- PII/phone detection is deterministic pattern matching with known false-negative gaps (see `PiiRedactor`'s Javadoc) -- not a claim of complete coverage.
- Prompt-injection detection is a small, conservative phrase list, not a general classifier -- the real protection is architectural (untrusted-data boundaries), this is a visibility/flagging aid.
- Outbound voice calling's own quiet-hours/do-not-call/rate-limit safeguards (`OutboundCallPolicyService`) are not yet wired to the new per-organization business-hours config -- see "Business hours" above.
- `AddCrmNoteTool`/`LeadCaptureTool` have no dedicated guardrail checks beyond the blanket `requireApprovalForAllTools` switch (the phase's own examples -- "required fields," "duplicate policy," "permitted categories" -- are a documented future extension, not implemented in V1).
- Output guardrail enforcement never re-generates a response with a second LLM call (no `REGENERATE` action implemented) -- a forbidden-phrase/PII-blocked response is always replaced with a fixed safe message instead, deliberately avoiding an extra `LlmUsageGuard` cost/complexity for V1.

## Model Router + Cost Optimization

Chooses which LLM/model handles each agent turn (and each voice streaming round) to optimize cost/latency **within a safe quality boundary** -- built by inserting one new decision point in front of the existing `LlmUsageGuard` call, never a second `AgentRuntime`, `ToolExecutor`, billing system, or quota system.

### Architecture

```
AgentRuntime -> ModelRouter -> selected provider/model -> LlmUsageGuard (unchanged quota/billing) -> LLM
RealtimeAgentTurn -> StreamingModelRouter -> selected StreamingLlmProvider -> unchanged streaming quota accounting -> LLM
```

`ModelRouter`/`StreamingModelRouter`/`ModelRoutingPolicy` (new, `com.aiagent.platform.router`) decide ONLY which model handles a round -- never authorization, tool permission, approval, tenant, RAG-permission, or billing decisions. The only seam into the rest of the system is an additive `ModelRouteOverride` parameter on a new `LlmUsageGuard#executeCompletion` overload; the pre-existing 6-arg overload delegates with `null` and is byte-for-byte unchanged, so every pre-Phase-N caller and test is unaffected.

### Model catalog

`app.llm.models.catalog` (`application.yaml`) lists each known model as a provider-neutral `LlmModelDefinition`: provider, model ID, display name, tier, tool-calling support, streaming support, context window, enabled. **Deliberately carries no pricing fields** -- cost estimation exclusively reuses the existing `LlmPricingService`, never a second, invented pricing table. Ships with 6 illustrative entries (Anthropic Haiku/Sonnet/Opus, OpenAI Mini/GPT-5/Pro across FAST/BALANCED/PREMIUM) -- update the catalog, not Java code, to add/retire a model.

### Tiers: FAST / BALANCED / PREMIUM

Three deterministic tiers (`ModelTier`, ordinal-ordered). A turn's complexity signal (`ModelRoutingPolicy#computeComplexityTier`) is computed from plain structural facts, never an LLM classifier:
- **PREMIUM**-worthy: a previous round in this turn already failed, this is the 3rd+ LLM round-trip, 2+ tool calls already executed this turn, or the prompt is unusually long (>~8000 estimated tokens).
- **BALANCED**-worthy: tools are offered, RAG or memory context is present, or this is a follow-up round.
- **FAST**: none of the above -- a short, first-round, tool-free, context-free request.

### FIXED vs. AUTO

Every agent has a `modelRoutingMode` (`FIXED` by default -- V27 migration, zero behavior change for every pre-existing agent) or `AUTO`. **FIXED is an unconditional passthrough**: the agent's own configured provider/model is always used, exactly as before this phase existed. AUTO consults, in order: the agent's own `preferredModelTier` (a floor) and `maxModelTier` (a ceiling) -> the organization's plan-allowed tiers (`PlanLimitService#allowedModelTiers`, a ceiling that always wins) -> the automatic complexity-based router. **Explicit customer configuration (FIXED mode, or an agent's own max tier) is never silently overridden** -- the plan ceiling can only ever clamp AUTO mode down, never force a FIXED agent onto a different model.

### Tool-aware, RAG-aware, and voice-aware routing

A candidate model MUST support tool calling if tools are offered, MUST support streaming if the caller requires it (voice), and MUST have a large enough context window for the current prompt -- capability is never traded away for cost. If no compatible model exists at the target tier, the search degrades to progressively lower tiers (never higher -- a lower tier is a capability subset, never an upgrade) before finally falling back to the agent's own already-working configured model as an absolute last resort (`reasonCode=NO_COMPATIBLE_MODEL_IN_CATALOG`). Voice's `StreamingModelRouter` always requires streaming capability and routes once per turn (not per streaming round, for latency); it is unaffected by, and does not alter, `VOICE_REALTIME_ENABLED`/`VOICE_REALTIME_LLM_STREAMING_ENABLED`.

### Plan-aware routing

`PlanLimits.allowedModelTiers` (`app.billing.plans.{free,starter,pro,business}.allowed-model-tiers` in `application.yaml`) defines which tiers each plan may reach in AUTO mode -- e.g. FREE is FAST-only, PRO/BUSINESS reach PREMIUM. An organization with no billing row yet is unrestricted (matching `PlanLimitService`'s existing "not onboarded = not enforced" convention), never a FREE-equivalent default. Plan names are never hardcoded in router code -- only tier sets, read live on every request (a plan upgrade changes routing on the very next turn, no redeploy).

### Cost estimation

Reuses `LlmPricingService#estimateCostUsd` exclusively for the model actually selected (post-degradation, never the originally-targeted tier). `costEstimated=false`/`estimatedCostUsd=null` whenever pricing is unknown -- never a fabricated number.

### Provider fallback

If the primary candidate's LLM call itself fails, `AgentRuntime` retries **once** with the router's first fallback candidate (a same-or-lower-tier, capability-compatible alternative); if that also fails, the ORIGINAL exception is rethrown (never the fallback's), preserving exact exception-type compatibility for every existing caller. **This retry is always safe regardless of turn history**: a round's own tool calls only ever execute after that round's LLM response has already succeeded, so a round that failed at the LLM-call stage has, by construction, no tool call of its own to repeat. FIXED-mode agents have no fallback candidates (`ModelRouteDecision.fixed`) -- an unavailable FIXED model fails the turn cleanly rather than being silently substituted.

### Trace + evaluation integration

The existing `LLM_CALL` trace step is enriched with two new optional columns (`modelTier`, `routeReason`) -- no new trace hierarchy. `EvaluationCase.expectedModelTier` (optional) lets a regression case assert which tier a turn was actually routed to, checked against the real trace's `LLM_CALL` step(s) by `EvaluationScorer`, never a second, independently-computed value.

### APIs

`GET`/`PUT /api/organizations/{id}/agents/{agentId}/model-routing` (mode, preferred/max tier) and `POST .../model-routing/explain` (a side-effect-free routing simulation -- **never calls an LLM**, pure `ModelRoutingPolicy` computation, useful for debugging/transparency). Reuses the existing `AGENT_VIEW`/`AGENT_MANAGE` permissions -- routing mode is agent configuration, not a meaningfully different authority, so no new permission was introduced.

### Frontend

Each agent's "Model Routing" tab: Fixed vs. Automatic, and (when Automatic) an optional preferred/maximum tier -- plain language, no exposed internal scoring. The Trace Viewer's LLM_CALL steps now show the tier used and the routing reason code alongside provider/model/tokens.

### Security

The router never trusts a model ID, provider, or tier from the frontend or from the LLM's own output -- `RouteExplanationRequest` has no such field at all, and free-text input is never parsed semantically for model selection. A client raising an agent's `maxModelTier` to PREMIUM can never exceed the organization's actual plan ceiling. Cross-tenant model-routing configuration access 404s (same tenant-scoping convention as every other agent-scoped endpoint). Guardrail enforcement is completely independent of routing mode -- a blocked topic never reaches the LLM regardless of FIXED/AUTO.

### Known V1 limitations (documented honestly)

- **Routing is fully deterministic in V1** -- no LLM-based intent/complexity classifier; complexity is inferred from structural signals only (tool/RAG/memory presence, round number, prompt length, prior failures). Semantic routing (e.g. classifying "is this question hard?") is a documented future phase, not implemented here.
- Cost budgeting is per-request estimation only (reusing `LlmPricingService`) -- monthly cost budgets are not implemented; the existing token/request quota system (`OrganizationLlmQuota`) remains the sole hard spend limit.
- Voice's initial PENDING usage-record placeholder briefly shows the agent's own (not yet routed) provider/model until the streaming completion finalizes it -- a minor, harmless cosmetic gap, not a billing or authorization issue.
- Real-provider voice routing validation (an actual streaming call to a FAST vs. BALANCED model against live Anthropic/OpenAI APIs) is deferred to the same staging validation process used for Voice Production Readiness -- this phase's automated tests mock every provider call, as with every other phase.

## Outcome Analytics + Business Impact

Connects data this platform already tracks (conversations, leads, appointments, calls, tools, CRM syncs, emails, AI cost) into an industry-neutral answer to "how much business value did my AI agent create?" -- built as one generic outcome framework, never per-industry analytics classes.

### Architecture

```
Agent Execution -> Business Event -> OutcomeEvent -> Aggregation -> Analytics API -> Dashboard
```

`com.aiagent.platform.analytics` is new. `OutcomeEventService#record` is the ONLY place `OutcomeEvent` rows are written, called from the handful of EXISTING services that already own a genuine, trusted domain transition -- `LeadService`, `AppointmentService`, `TransferToHumanTool`, `VoiceSessionService`, `CrmSyncService`, `SendEmailTool`. No new billing system, quota system, model-router change, or workflow engine was introduced.

### Outcome model

`OutcomeEvent`: `organizationId`, `agentId`, `conversationId` (nullable), `channel` (nullable, resolved from the conversation, `null` when unknown -- never guessed), `outcomeType`, `outcomeStatus` (`SUCCESS`/`FAILED`/`CANCELED`), `sourceType`/`sourceId` (points back at the authoritative row -- a `Lead`, `Appointment`, `VoiceSession`, or `Conversation`), `occurredAt`, a small non-PII `metadata` JSON blob. Append-only, never updated.

**`OutcomeType`** (evidence-based, deliberately NOT the full list the phase's own spec offered as "possible"): `LEAD_CREATED`, `LEAD_QUALIFIED`, `APPOINTMENT_BOOKED`, `APPOINTMENT_COMPLETED`, `APPOINTMENT_CANCELED`, `HUMAN_HANDOFF`, `CALL_COMPLETED`, `CRM_SYNCED`, `EMAIL_SENT`. `CONVERSATION_RESOLVED`, `FOLLOW_UP_SCHEDULED`, `FEEDBACK_COLLECTED`, and `CUSTOMER_OPT_OUT` were evaluated and left out -- this codebase has no existing trusted domain transition to back them honestly (conversations never transition to a "resolved" state, there is no follow-up/feedback/opt-out mechanism at all). Adding them would mean fabricating a signal.

### Event generation -- trusted transitions only

Never emitted because the model said something in text. Only emitted when a real, already-committed domain action happened:
- `LeadService#captureLead` (new lead) -> `LEAD_CREATED`; the new `LeadService#updateStatus`/`LeadController PATCH .../leads/{id}/status` transitioning a lead TO `QUALIFIED` -> `LEAD_QUALIFIED` (the only `LeadStatus` this catalog has a dedicated outcome for).
- `AppointmentService#bookAppointment` success -> `APPOINTMENT_BOOKED`; the new `AppointmentService#updateStatus`/`AppointmentController` (new, read+status-update only) transitioning to `COMPLETED`/`CANCELLED` -> `APPOINTMENT_COMPLETED`/`APPOINTMENT_CANCELED` (`AppointmentStatus.COMPLETED` is a new, additive enum value -- appointments were previously only ever `BOOKED`/`CANCELLED`, with `CANCELLED` itself never actually reachable before this phase either).
- `TransferToHumanTool` execution (a genuinely executed tool call, past every guardrail/policy check -- not just LLM text) -> `HUMAN_HANDOFF`.
- `VoiceSessionService`'s single shared `finalize(session)` (called from both the Twilio-webhook and orchestrator-decided call-end paths) when the final status is `COMPLETED` -> `CALL_COMPLETED`.
- `CrmSyncService` successful sync -> `CRM_SYNCED` (idempotent per lead -- tracks "was this lead ever synced," not one row per attempt).
- `SendEmailTool` successful send -> `EMAIL_SENT`.

None of these fire during evaluation/replay dry-runs (`ToolExecutionContext#dryRun()`) -- a dry-run turn is not a real customer interaction and must never inflate real analytics.

### Source of truth

`OutcomeEvent` is never authoritative for the underlying fact -- `Lead`/`Appointment`/`VoiceSession`/the CRM mapping remain the system of record; `OutcomeEvent` exists purely so analytics has one place to aggregate business outcomes from. Guardrail/approval-interaction analytics (section 22) deliberately reads directly from the EXISTING `AgentTraceStep` (`GUARDRAIL` steps) and `ApprovalRequest` tables instead of duplicating them into a second `OutcomeEvent` copy.

### Attribution + multi-channel

`channel` is resolved once, at write time, from the trusted `conversationId` -- never guessed, and never duplicated across channels for the same business outcome (one lead is one `LEAD_CREATED` row regardless of how many channels it was later touched from). A `conversationId` that cannot be resolved leaves `channel=null` ("unknown"), which the API surfaces as its own bucket rather than silently dropping it. `EMAIL_SENT`/`HUMAN_HANDOFF` have no dedicated persisted entity of their own, so they use the conversation id as their idempotency source -- meaning at most one of each is ever counted per conversation in V1 (a documented, honest simplification, not a duplicate-counting risk).

### Funnel

Conversations -> Leads -> Qualified -> Appointments Booked -> Appointments Completed (`GET .../analytics/funnel`) -- purely descriptive of whatever actually happened; an organization with no leads/appointments concept simply sees zeros, never an error.

### Core metrics + definitions (`GET .../analytics/outcomes`)

Conversations, unique customers (distinct leads captured), leads created, qualified leads, appointments booked/completed/canceled, human handoffs, calls completed, emails sent, CRM syncs. **`leadConversionRate`** = qualified leads ÷ leads created (a fraction, e.g. `0.5`). **`appointmentConversionRate`** = appointments booked ÷ conversations. **`aiHandledPercentage`** = (conversations − human handoffs) ÷ conversations × 100 (already a percentage, e.g. `92.0`). **`averageResponseLatencyMs`** reuses the existing `AgentTrace.durationMs`. Every rate is `null` (never `0` or an exception) when its denominator is zero. **Not computed in V1** (no trusted source yet): resolution rate, average time to resolution, feedback collected -- see Known Limitations.

### Cost vs. outcome

Reuses the EXISTING `LlmPricingService` exclusively, grouped by provider/model (a handful of rows, never one row per raw usage record). `costEstimated=true` only when pricing was known for every group with nonzero usage; otherwise cost is `null`, never a fabricated or partial number. `costPerQualifiedLead`/`costPerAppointment` are `null` when their denominator is zero. **Channel-level cost is not available in V1** -- `LlmUsageRecord` (the authoritative usage/cost source) has no channel column, and adding one would mean widening a heavily-used, quota-enforcing hot-write-path table for analytics-only convenience; documented as a limitation rather than done.

### Estimated business value (never actual revenue)

Optional, per-organization `OrganizationOutcomeValueConfig` (lazily created on first write, mirroring `OrganizationBilling`'s pattern): currency, estimated value per lead/appointment/conversion. `estimatedValuePerConversion` is applied to **completed appointments** -- this catalog has no dedicated "lead converted" outcome type, and a completed appointment is the closest genuinely trusted transition to "a conversion" V1 tracks. Whenever any value is configured, the computed total is ALWAYS labeled `"Estimated value influenced"` in the API response -- never `"Actual revenue"`. `null` (not `$0`) when nothing is configured.

### Channel + agent performance

`GET .../analytics/channels` / `.../analytics/agents` -- conversations/leads/qualified/appointments/handoffs per channel or agent, using normalized rates (never raw-count ranking). Agents with zero conversations in the selected range are omitted from the agent breakdown (comparing an inactive agent isn't meaningful).

### Time range + timezone

`from`/`to` (optional `Instant` query params); defaults to the last `app.analytics.default-range-days` (30) when omitted. **Timezone**: this codebase has no organization-level timezone field -- date-range filtering against `LocalDateTime` columns (`Conversation.createdAt`, `AgentTrace.startedAt`, `ApprovalRequest.createdAt`) uses the SERVER's own default zone, matching how every `@CreatedDate` column in this codebase is already implicitly captured (never a hardcoded UTC that would silently disagree with them and exclude in-range rows). `OutcomeEvent.occurredAt` itself is a pure `Instant`, unaffected. Not currently configurable per organization.

### Trace linkage + evaluation separation

Drill-down (`GET .../analytics/outcomes/{outcomeType}`) includes a best-effort `traceId` -- the most recent `AgentTrace` for the same conversation at or before the event's own timestamp; `null` if none found. Never a duplicate copy of trace content, always the real trace id. Evaluation scores (Phase L) and business outcomes are two SEPARATE categories, never conflated -- a successful evaluation run proves the agent followed expected behavior, not that a customer converted.

### Failure tolerance (hard requirement)

`OutcomeEventService#record` runs in its own `PROPAGATION_REQUIRES_NEW` transaction wrapped in try/catch -- a failure recording an outcome event is logged at WARN and swallowed, and can NEVER roll back or otherwise affect the caller's own already-in-progress business transaction (a lead capture, an appointment booking). Outcome analytics is observability, never the transactional source of truth. Idempotency is a real Postgres `INSERT ... ON CONFLICT DO NOTHING`, keyed on `(organizationId, outcomeType, sourceType, sourceId)` -- a retried request or duplicate webhook delivery is a silent no-op, never a duplicate row.

### APIs + permissions

`GET/PUT .../analytics/value-config`, `GET .../analytics/{outcomes,funnel,channels,agents,cost,guardrails}`, `GET .../analytics/outcomes/{outcomeType}` (paginated drill-down). Read access uses the new `ANALYTICS_VIEW` permission (seeded to OWNER/ADMIN/MEMBER/VIEWER -- analytics is fully read-only aside from value-config); the value-config write reuses the EXISTING `ORGANIZATION_MANAGE` permission (OWNER/ADMIN only) rather than inventing a second management permission for one small config write.

### Frontend

New "Analytics" dashboard page (`/organizations/{id}/analytics`): core metric cards, AI cost + estimated business value, a funnel, channel/agent performance tables, date-range presets + agent/channel filters, and a small business-value configuration form. Every unknown/undefined figure renders as `"--"`, never a fabricated `$0.00` or `0%`. Guardrail/policy-interaction analytics has a backend API (`GET .../analytics/guardrails`) but no dedicated frontend view yet -- a documented V1 scope trim, not an oversight.

### Database

New migration `V29__add_outcome_events_organization_foreign_keys.sql` -- `V28` (the original `outcome_events`/`organization_outcome_value_config` tables) shipped without a foreign key back to `organizations`, unlike every other per-organization table in this codebase; since V28 was already applied (its checksum locked), V29 adds the missing `ON DELETE CASCADE` foreign keys additively rather than editing V28. V1-V27 remain untouched.

### Known V1 limitations (documented honestly)

- Resolution rate, average time to resolution, and feedback-collected are NOT computed -- no trusted domain source exists yet (conversations never transition to a "resolved" state; there is no feedback-collection mechanism).
- `CONVERSATION_RESOLVED`, `FOLLOW_UP_SCHEDULED`, and `CUSTOMER_OPT_OUT` are not implemented outcome types for the same reason.
- Channel-level AI cost is not available (`LlmUsageRecord` has no channel column).
- `EMAIL_SENT`/`HUMAN_HANDOFF` are capped at one counted occurrence per conversation (no better persisted identifier exists for them in V1).
- Timezone handling uses the server's own default zone, not a per-organization setting.
- Guardrail/policy-interaction analytics has a backend API without a dedicated frontend view yet.

## Instagram Channel + Social Lead Automation

Instagram is a **channel**, not a second AI pipeline. An inbound Instagram DM flows through the exact same `ChatService` → `AgentRuntime` → RAG/memory/tools/Human Approval/Guardrails → `LlmUsageGuard` → LLM pipeline every other channel (Website, WhatsApp, Voice) already uses — nothing about that pipeline was duplicated or modified for this phase. **Nothing here is required to run the app.** With no Meta credentials configured, the app boots normally, every other channel keeps working, and the Instagram connect action safely reports "not available" instead of crashing.

### Architecture

`InstagramWebhookController`/`InstagramWebhookService` verify Meta's webhook signature and normalize Meta's Messenger-Platform-style payload (`entry[].messaging[]`, distinct from WhatsApp Cloud API's own `entry[].changes[].value.messages[]` shape) into an app-level `InboundInstagramMessage` — Meta's raw JSON is never leaked past this point. `InstagramChannelAgentRouter` resolves the receiving Instagram professional account to an organization and default agent entirely server-side; a customer's message can never specify or influence which organization, agent, or tenant it reaches. `InstagramChatService` (the channel adapter) then resolves or creates a **stable, identity-derived conversation** (`visitorId = "instagram:" + externalUserId`, `Conversation.channel = INSTAGRAM`) and calls the exact same `ChatService.sendMessage` every other channel calls. The response is normalized back out through `InstagramProvider` (a Meta-specific implementation, `MetaInstagramProvider`, behind a provider-neutral interface — `AgentRuntime` and every tool have zero knowledge Meta or Instagram exist at all).

Meta echoes the platform's own outbound replies back through the *same* webhook (`message.is_echo == true`) — `InstagramWebhookService` explicitly filters these out before they are ever converted to an inbound message, preventing an infinite reply loop. Processing is fully **synchronous** within the webhook request, matching every other channel's pattern.

### Meta API decision (documented assumption — verify before production use)

This phase targets **"Instagram API with Instagram Login"** — the newer Meta product that authorizes directly against an Instagram professional account without requiring a linked Facebook Page (unlike the older "Instagram API with Facebook Login"). Instagram Messaging is a standard **OAuth 2.0 authorization-code redirect flow**, structurally different from WhatsApp Cloud API's Embedded Signup popup — see `InstagramOAuthService`'s Javadoc for the full reasoning. This integration therefore reuses the same provider-neutral `OAuthState`/`OAuthStateRepository` server-side-redirect infrastructure Google Calendar and HubSpot already use, **not** WhatsApp's `FB.login` pattern.

The exact endpoint paths (`api.instagram.com/oauth/access_token`, `graph.instagram.com/v21.0/...`), the two-step short-lived → long-lived token exchange, and the default OAuth scopes (`instagram_business_basic,instagram_business_manage_messages`) reflect this phase's best-effort reading of Meta's published documentation and have **not been verified against a live Meta app** (no Meta staging credentials were available while building this phase). If Meta's actual current requirements differ, only `InstagramApiClient`'s URLs/field names need to change — no caller depends on Meta's specific shapes.

### One-time Meta developer setup (platform owner only — never per-customer)

This application cannot create or verify Meta business assets on your behalf; the steps below are performed once by whoever operates this platform, in [Meta's developer console](https://developers.facebook.com/):

1. Create a Meta App (or reuse the existing WhatsApp one) with the **Instagram** product added, using **"Instagram API with Instagram Login"**.
2. Note the App ID (`META_INSTAGRAM_APP_ID`) and App Secret (`META_INSTAGRAM_APP_SECRET`) from Settings → Basic.
3. Configure a valid OAuth **Redirect URI**: `https://<your-api-host>/api/public/integrations/instagram/callback` — this is `META_INSTAGRAM_REDIRECT_URI`.
4. Under Instagram → Configuration, set the **Webhook URL** to `https://<your-api-host>/api/public/instagram/webhook` and a **Verify Token** of your choosing — the same value goes in `META_INSTAGRAM_VERIFY_TOKEN`. Subscribe to the `messages` webhook field.
5. Confirm the required scopes/permissions and complete Meta's App Review for Instagram Messaging before going live with real customers — this application cannot do this step for you, and the exact review requirements are Meta's to define, not this codebase's.

Once this one-time setup is done, individual customer organizations connect their own Instagram professional account entirely through the dashboard (see below) — no further platform-owner involvement per customer.

### Environment variables

None of these are required to start the app on any profile.

| Variable | Purpose |
|---|---|
| `META_INSTAGRAM_APP_ID` | The platform's Meta App ID for the Instagram product. |
| `META_INSTAGRAM_APP_SECRET` | Used for the OAuth token exchange and to verify the `X-Hub-Signature-256` header on every inbound webhook delivery — an unsigned/forged payload is never processed. Never logged, never returned by any API response. |
| `META_INSTAGRAM_REDIRECT_URI` | The registered OAuth redirect URI Meta sends the browser back to after consent. |
| `META_INSTAGRAM_VERIFY_TOKEN` | Compared against `hub.verify_token` during Meta's one-time webhook subscription handshake. Never logged. |
| `APP_INSTAGRAM_ENCRYPTION_KEY` | Base64-encoded 32-byte AES-256 key encrypting the stored Meta access token at rest — its own isolated key, separate from Google Calendar's/HubSpot's/WhatsApp's. |
| `META_INSTAGRAM_AUTH_BASE_URL`, `META_INSTAGRAM_TOKEN_BASE_URL`, `META_INSTAGRAM_API_BASE_URL`, `META_INSTAGRAM_OAUTH_SCOPES`, `META_INSTAGRAM_CONNECT_TIMEOUT_SECONDS`, `META_INSTAGRAM_READ_TIMEOUT_SECONDS` | Meta endpoint base URLs, OAuth scopes, and HTTP timeouts — sensible defaults, rarely need overriding. |

### Client connection flow (per customer)

Dashboard → Organization Settings → Integrations → **Instagram** → *Connect Instagram* calls `POST .../instagram/connect`, which persists a single-use, expiring, tenant-bound `OAuthState` row and returns Meta's authorization URL; the whole browser navigates there. After the customer approves on Meta's own consent screen, Meta redirects to the public `GET /api/public/integrations/instagram/callback` endpoint, which resolves the target organization **only** from the server-side `OAuthState` row (never from any request parameter), exchanges the code for a token, independently verifies that token via a live `/me` call before trusting it, and redirects the browser back to the dashboard with `?instagram=connected` or `?instagram=error`. After connecting, the organization owner/admin selects which agent handles that account (`PUT .../instagram/default-agent`, validated server-side to belong to the same organization).

### Webhook verification and idempotency

`GET /api/public/instagram/webhook` handles Meta's one-time subscription handshake — returns the challenge only when `hub.verify_token` matches `META_INSTAGRAM_VERIFY_TOKEN` exactly, 403 otherwise (including when unconfigured — a safe-closed default for local development). `POST /api/public/instagram/webhook` verifies the `X-Hub-Signature-256` HMAC-SHA256 header against the raw request body before ever parsing it for content — a missing or invalid signature is rejected with 400. Every inbound message's Meta-assigned id is recorded in `instagram_inbound_events`, whose `provider_message_id` column carries a real, database-enforced unique constraint (`INSERT ... ON CONFLICT DO NOTHING`, not an in-memory cache) — a Meta redelivery of the same message is detected and dropped before any LLM call, lead, appointment, email, or CRM write can happen a second time.

### Identity, memory, and tools

An Instagram customer's memory subject is derived from the same conversation's verified `visitorId` (`instagram:<externalUserId>` → `MemorySubjectType.INSTAGRAM_USER`), via `MemorySubjectRef.fromVisitorId` — the identical trust boundary the web channel's `WEB_VISITOR` and WhatsApp's `WHATSAPP_PHONE` subjects already rely on. Every tool already enabled for an agent (knowledge search, lead capture, calendar booking, CRM sync, email, memory) works unchanged over Instagram — no tool contains any Instagram-specific logic; all of them depend only on the channel-agnostic `ToolExecutionContext`. Lead capture, CRM sync, appointment booking, and outcome analytics therefore all apply automatically with `channel = INSTAGRAM` — zero Instagram-specific business logic exists anywhere in those systems.

### Human Approval over Instagram

A `REQUIRE_APPROVAL` tool call pauses exactly as it does for every other channel — the customer receives only the existing, generic "this needs a quick review" message over Instagram, never any internal tool/argument/approval-id detail. Once a human approves or rejects from the dashboard, `ApprovalService` resumes the paused agent run and actively pushes the final resumed response back out over Instagram via `InstagramOutboundDispatcher` (a no-op for every non-Instagram conversation), since there is no still-open HTTP request from the original webhook delivery to return the answer to.

### Rate limiting and plan gating

The public webhook POST endpoint is rate-limited per client IP (`app.rate-limit.instagram-webhook.*`), on top of every existing protection. Connecting Instagram is a plan-gated capability (`BillingCapability.INSTAGRAM`, enabled on Pro/Business plans — see the Billing section above); an already-connected account remains fully functional after a downgrade, only *initiating a new connection* is blocked, returning HTTP 402. Every Instagram-triggered LLM call goes through the exact same `LlmUsageGuard`/`OrganizationLlmQuota` enforcement as every other channel — there is no separate Instagram quota.

### Security

- **Tenant isolation**: an Instagram professional account's id (`instagramBusinessAccountId`) is globally unique (a real database constraint) and is the only thing `InstagramChannelAgentRouter` ever trusts to resolve an organization — never anything from the message content itself. A prompt-injection attempt asking the agent to "act as" or reveal another organization's data cannot succeed because tool execution always uses the trusted, server-resolved `ToolExecutionContext`, never anything from the model's own output.
- **No secrets in responses or logs**: the Meta access token is AES-256-GCM encrypted at rest with its own isolated key (`InstagramTokenEncryptor`) and is never returned by any API response, logged, or included in an exception message; `META_INSTAGRAM_APP_SECRET`/`META_INSTAGRAM_VERIFY_TOKEN` are never logged, including on a failed verification attempt.
- **Safe failure on unsupported content**: a message type this phase doesn't support (image, story reply, ...) gets a short, user-friendly text reply — the webhook handler never crashes on an unrecognized payload shape.
- **No message loops**: Meta's own echo of the platform's outbound replies is explicitly filtered out before ever reaching the chat pipeline.
- **V1 scope**: text messages only; no bulk/proactive outreach, no cold-DM automation, no follow/unfollow automation — only provider-approved, policy-compliant conversational responses to inbound messages.

### Local development

With no `META_INSTAGRAM_*` variables set, the app boots normally; the Instagram tab shows "Not connected" with a clear message that platform setup is required, and every other feature (web chat, WhatsApp, Voice, the embeddable widget, Calendar/CRM/email integrations, billing) is completely unaffected. Automated tests never call the real Meta Graph API — `InstagramApiClient` is mocked in every test that exercises the connection/webhook flow. Manually verified against a live local process (see the phase report): with Meta credentials fully unset, status reads `NOT_CONNECTED`, `POST .../instagram/connect` fails safely with 503, and webhook verification fails safely with 403; with only a local webhook secret configured (no real Meta app), signed webhook deliveries to an unrecognized account were measured at ~4.4ms average round-trip and duplicate deliveries at ~1.8ms average (idempotency short-circuit) on a local development machine — not a production benchmark.

### Known V1 limitations (documented honestly)

- Only "Instagram API with Instagram Login" is targeted; the exact endpoint paths/scopes have not been verified against a live Meta app (no staging credentials were available while building this phase).
- Text messages only — images, story replies, quick replies, and interactive messages are not implemented (the `InboundInstagramMessage`/`InstagramApiClient` abstractions are designed so this is additive later, not a redesign).
- No bulk/proactive Instagram outreach of any kind — by design, not an oversight (see the phase's explicit compliance requirements).
- No cross-channel auto-handoff (Instagram → WhatsApp/Voice/Email) — only the minimal shared channel abstraction needed for a future phase to add this deliberately.
- No dedicated "Verify Connection" frontend action — the existing status endpoint (reflecting `CONNECTED`/`ERROR` from the last real Meta call) already serves as the practical signal; a dedicated non-message-sending verification call was not added in V1.

## Customer 360 + Cross-Channel Journey Automation

Automatically follows up with a lead across channels -- WhatsApp, Instagram, Voice -- ONLY when
the organization's plan, its actual channel connection, the customer's reachability, and their
consent all allow it at the exact moment a step runs. The Journey Engine orchestrates; it never
becomes a second AI brain -- every actual message/call goes through the exact same `ChatService`/
`AgentRuntime`/`OutboundCallService` pipeline every other channel already uses.

### Source channel vs. follow-up channel

Deliberately separate concepts. A lead's `sourceChannel` (where they came from) is never forced to
equal a step's `preferredChannel` (which channel that specific outreach attempt should try):

```
WhatsApp lead   → WhatsApp follow-up → Voice only if subscribed+connected+consented
Voice lead      → Voice follow-up    → WhatsApp only if subscribed+connected+consented
Instagram lead  → Instagram → WhatsApp → Voice   (each a separate step; any step whose channel
                                                    isn't eligible is safely skipped, and the
                                                    journey moves on to the next step)
```

### The hard requirement: channel entitlement

**The existence of a phone number never implies Voice permission — or any other channel's
permission.** Before any outbound action, `ChannelEntitlementResolver` checks, freshly, every
single time (never cached, never trusted from journey-creation time):

1. Plan capability (`BillingCapability.WHATSAPP`/`INSTAGRAM`/`VOICE`)
2. Channel connection (a real `CONNECTED` WhatsApp/Instagram/Voice connection row)
3. Customer reachability (a `CustomerChannelIdentity` exists and is `reachable`)
4. Opt-out (channel-agnostic, plus Voice's existing `DoNotCallEntryRepository`)
5. Business hours (reuses `GuardrailEngine`'s existing window check)
6. Rate limit (a per-organization-per-channel hourly ceiling on successful actions)

`WEB` is never a valid proactive follow-up channel — a web visitor token has no durable,
push-capable address. A plan downgrade, a channel disconnect, or an opt-out recorded ten seconds
ago is honored on the very next attempt, because this check runs fresh at execution time, never at
journey-creation time.

### Customer 360 + identity linking

A lightweight `Customer` anchor row aggregates existing information (never replaces
Lead/Conversation/Memory): one row per verified/observed `CustomerChannelIdentity` (a WhatsApp
phone, an Instagram IGSID, a voice caller number). The **only** automatic identity link this phase
performs is a same-organization, same-normalized-phone match between two provider-verified,
phone-native channels (`WHATSAPP`/`VOICE`) — e.g. a customer who calls in on Voice and later
messages the same number on WhatsApp resolves to the same `Customer`. Names, emails, companies, and
LLM guesses never merge identities.

### Journey model

`CustomerJourney` (mutable "live" definition, editable in the dashboard) → `JourneyStep`s (`TRIGGER`,
`WAIT`, `CONDITION`, `SEND_MESSAGE`, `MAKE_CALL`, `UPDATE_STAGE`, `HUMAN_HANDOFF`, `END` — a small,
closed vocabulary, never a scripting language) → `JourneyExecution` (one customer's run). An
execution **freezes a snapshot** of the journey's steps at start time — editing a journey later can
never retroactively change an already-running execution's behavior (journey versioning by
snapshot, not by mutable shared state).

Triggers are trusted business events only (`LEAD_CREATED`, `LEAD_QUALIFIED`, `APPOINTMENT_BOOKED`,
...) — fired by `LeadService`/`AppointmentService` immediately after their own durable write,
exactly like they already fire `OutcomeEventService` — never based on raw LLM output.

**Channel selection**: for a `SEND_MESSAGE`/`MAKE_CALL` step, the candidate list is the step's
preferred channel (or the execution's source channel if unset) followed by same-action-type
fallback channels, evaluated in order. The first `AVAILABLE` one wins. If none are eligible, the
step's action is recorded `SKIPPED` and the execution simply advances to the next step — which is
how "Instagram → WhatsApp → Voice, but Voice isn't subscribed" naturally becomes "Instagram →
WhatsApp → END" without any special-case branching logic.

**Customer-response cancellation**: a genuine reply on WhatsApp or Instagram (hooked at the
webhook-service layer, so it can never be confused with the journey engine's own proactive
messages) cancels any still-`PENDING` execution for that customer — the live conversation takes
precedence, and no duplicate automated outreach is ever sent. (Voice inbound cancellation is a
documented V1 limitation — Voice's real-time streaming pipeline has no equivalent single choke
point yet.)

### Reuse, not duplication

- `SEND_MESSAGE` delegates to `WhatsAppChatService`/`InstagramChatService`'s existing
  `handleInboundMessage` — resolve-or-create the stable conversation, run the real
  `ChatService`/`AgentRuntime` (memory, RAG, tools, guardrails, approval all apply automatically),
  dispatch the response. The step's `purpose` field is a journey-author-written instruction (e.g.
  "Follow up on their interest in a 2BHK apartment") — the LLM crafts the actual customer-facing
  wording, the journey engine never becomes a second AI brain.
- `MAKE_CALL` never talks to Twilio directly — it only creates an `OutboundCallSchedule` row via a
  new trusted, system-triggered entry point on the existing `OutboundCallService`; the existing
  `OutboundCallScheduler`/`OutboundCallPolicyService` pipeline (do-not-call, quiet hours,
  concurrent/hourly/daily limits, monthly minute quota) takes it from there, completely unmodified.
- Trace, Outcome Analytics, Guardrails, Approval, Billing quota enforcement all apply automatically
  the moment a journey action reaches the real pipeline — zero journey-specific code exists in any
  of those systems.

### Idempotency and multi-instance safety

Every due `JourneyExecution` is claimed via one atomic conditional `UPDATE ... WHERE status =
'PENDING' AND next_run_at <= :now` (mirroring the existing `OAuthState#claim` pattern) — two
backend instances racing on the same due execution can never both win. Every concrete outbound
attempt additionally inserts a real, database-enforced `(executionId, stepId, attemptNumber)`
unique row via `INSERT ... ON CONFLICT DO NOTHING` before ever dispatching — defense in depth on
top of the atomic claim. `JourneyScheduler` is a lightweight `@Scheduled` poller (no Quartz),
processing one bounded action per execution per tick, with no long-held transaction across the
network call to WhatsApp/Instagram/Voice.

### Loop and duration protection

Every step transition increments a `transitionCount`; an execution exceeding a configurable
ceiling (`app.journey.max-transitions`, default 50) is force-`FAILED`, never allowed to loop
forever. Every execution has an `expiresAt` (`journey.maxDurationMinutes` from start, default 30
days) — checked before every action, never left running indefinitely.

### Generic external lead intake

`POST /api/public/lead-intake` lets an external platform (Zapier, a spreadsheet automation, a
custom webhook) submit a lead without ever choosing which organization/agent it belongs to — a
per-organization bearer API key (enabled via Organization Settings → Generic Lead Intake, shown
exactly once) is the ONLY signal that determines ownership. Only the key's SHA-256 digest is
stored (a high-entropy random secret needs no salted/slow hash, and a plain digest is indexable for
O(1) lookup — see `LeadIntakeService`'s Javadoc for why this is deliberately different from
password hashing). A synthetic, immediately-`CLOSED` `Conversation` is created purely to satisfy
`Lead`'s existing schema, and the request is handed to the exact same `LeadService.captureLead`
every other lead-capture path already uses — no second Lead/CRM model.

### RBAC

Two new permissions: `JOURNEY_VIEW` (read journeys/executions/Customer 360 — seeded to every role
including VIEWER, like `ANALYTICS_VIEW`) and `JOURNEY_MANAGE` (create/edit/enable/disable journeys,
manage the lead-intake credential — OWNER/ADMIN only, like `ORGANIZATION_MANAGE`). No separate
`CUSTOMER_VIEW` permission — Customer 360 read access reuses `JOURNEY_VIEW`.

### APIs

`GET/POST/PUT /api/organizations/{id}/journeys[/{journeyId}][/enabled]`,
`GET /api/organizations/{id}/journeys/executions[/{executionId}][/attempts]`,
`DELETE /api/organizations/{id}/journeys/executions/{executionId}` (cancel),
`GET/POST/DELETE /api/organizations/{id}/lead-intake`,
`GET /api/organizations/{id}/customers[/{customerId}]`,
public `POST /api/public/lead-intake`.

### Frontend

Journeys (list, a simple ordered-step-list builder — never a drag-and-drop canvas), Journey
Executions (list + detail showing exactly which channel was selected and why, or why it was
skipped), Customers (Customer 360: channels, leads, journeys), and a new "Generic Lead Intake" tab
in Organization Settings. Channel warnings (e.g. "WhatsApp is not connected yet") are shown in the
builder for guidance only — the backend (`CustomerJourneyService`) remains the sole authority.

### Database

New migration `V31__create_customer_360_and_journey_schema.sql` — purely additive: one nullable
`customer_id` column added to the existing `leads` table, plus six new tables (`customers`,
`customer_channel_identities`, `customer_journeys`, `journey_steps`, `journey_executions`,
`journey_action_attempts`, `lead_intake_credentials`). V1–V30 are never modified.

### Known V1 limitations (documented honestly)

- Voice inbound customer-reply cancellation is not wired (WhatsApp/Instagram are) — Voice's
  real-time streaming pipeline has no equivalent single choke point yet. (Still true as of Phase
  Q1 — see that section's own limitations.)
- The generic lead intake's `metadata` field is accepted by the request shape but not yet
  persisted anywhere beyond being folded into the lead's `source` text.
- ~~`CONDITION` steps are a reserved marker for V1 (always pass through)~~ — superseded by Phase
  Q1's real condition branching (a `conditionField == null` step still passes through, for
  backward compatibility with every journey created before that phase).
- ~~A process crash between an execution being claimed and its next state being persisted leaves
  that row stuck, requiring manual recovery~~ — superseded by Phase Q1's scheduler recovery sweep.
- ~~Customer 360 does not yet embed a customer's full conversation/appointment history~~ —
  superseded by Phase Q1's unified activity timeline.

## Journey Intelligence Upgrade (Phase Q1)

An incremental upgrade to the Customer 360 + Journey Automation system above — adds exactly three
capabilities on top of that already-shipped foundation, with **zero new architectural components**
(no second Journey Engine, no second scheduler, no second channel resolver, no second customer
identity system). `JourneyExecutionRunner` remains the sole execution engine; every existing
journey keeps behaving byte-for-byte the same unless it explicitly opts into the new fields.

### 1. Real condition branching

A `CONDITION` step can now genuinely branch true/false instead of always passing through. The
branch condition is a small, closed, whitelisted DSL — a `ConditionField` (18 values: customer
channel/opt-out/has-WhatsApp/has-phone/has-Instagram, lead status, journey stage/attempt count,
appointment status/scheduled time, last-interaction channel/direction/time, customer's
last-response time, current-time-within-business-hours, a specific channel's availability, and
whether the customer has replied), a `ConditionOperator` (12 values: equals, not-equals, greater/
less-than[-or-equal], is-true/false, is-present/not-present, in/not-in), and a plain string value —
**never** a general programming language, a raw expression, JSON, or anything the LLM can see or
influence.

- `ConditionContextBuilder` resolves every field from already-trusted backend records (the
  customer's own resolved identities, the linked Lead/Appointment, the execution's own fields, the
  same `GuardrailPolicyResolver`/`ChannelEntitlementResolver` every outbound action already uses) —
  never from message content, LLM output, or anything the customer typed.
- `ConditionEvaluator` is a pure, in-memory, no-I/O function of `(field, operator, value, context)`
  → boolean. Missing data is a deliberate, documented convention: every operator except
  `IS_PRESENT`/`IS_NOT_PRESENT` evaluates to `false` when the field's value is unknown — a
  condition step can never accidentally take its "true" branch off the back of missing data.
- A durable trace of every evaluation is written to `journey_condition_evaluations` (field,
  operator, result, which step it jumped to) plus a plain log line — read via
  `GET .../journeys/executions/{id}/condition-evaluations`.
- **Branch targets are indices, not ids.** Since `CustomerJourneyService.saveSteps` assigns a
  brand-new id to every step on every save, the API references `onTrueStepIndex`/
  `onFalseStepIndex` — 0-based positions within the SAME request's `steps` array — resolved to real
  ids via a two-pass save (generate every id first, then build/persist each step). The response
  echoes both the resolved ids and the recomputed indices, so the frontend editor can reload a
  journey and re-populate the builder.
- **Validated at save time, never at execution time**: a condition field without an operator, an
  operator that needs a value without one, a branch index out of range or pointing at itself, a
  `CHANNEL_AVAILABLE` condition naming an unparseable channel — all rejected by
  `CustomerJourneyService#validateSteps` before the journey is ever persisted, let alone executed.
- **Interaction with customer-response cancellation**: a genuine reply normally hard-completes a
  `PENDING` execution immediately (see the section above) — which would make a `CUSTOMER_REPLIED`
  condition step impossible to ever observe as `true`. `JourneyResponseListener` checks the
  execution's frozen step snapshot for a `CUSTOMER_REPLIED`-conditioned step; if one exists, the
  reply is recorded (`lastCustomerReplyAt`) and the execution stays `PENDING` instead of
  completing, so the next scheduler tick can evaluate the condition normally. Every other execution
  keeps the exact original hard-cancellation behavior, unchanged.

### 2. Complete Customer 360 timeline

`Conversation` and `Appointment` gained a nullable `customerId` (backfilled once, in `V32`, ONLY
from an already-trusted relationship this application itself established — a Lead's own
`customerId`, an Appointment's own `conversationId` — never guessed from name/phone/email text),
and are now resolved going forward: `WhatsAppChatService`/`InstagramChatService` resolve it at
conversation-creation time via the existing `CustomerIdentityService`; `AppointmentService`
derives it from the conversation's own resolved customer at booking time. Both fail open (never
block the real domain write if resolution comes back empty).

`GET /api/organizations/{id}/customers/{customerId}/timeline?page&size` merges Conversation, Lead,
Appointment, and JourneyExecution activity for one customer into a single, paginated,
`occurredAt`-DESC-sorted list. Implemented as a Java-side merge of four bounded,
customer-scoped queries rather than a SQL `UNION ALL` — `OutcomeEvent` has no direct `customerId`
column (only a polymorphic join through Lead/Appointment depending on `sourceType`), which was
judged too complex to add safely within this phase; `CALL` (`VoiceSession`) and CRM/approval/
channel-change events are the same kind of documented V1 gap (see limitations below).

### 3. Smart next-best-channel selection

A `SEND_MESSAGE` step can be set to `channelSelectionMode: SMART` (vs. the default `FIXED`, which
keeps Phase Q's exact original first-eligible-wins behavior unchanged). In `SMART` mode,
`JourneyExecutionRunner` evaluates every candidate channel through the SAME
`ChannelEntitlementResolver` (no short-circuit), collects only the ones already marked
`AVAILABLE`, and hands ONLY those to `SmartChannelSelector` to rank — **this is structural, not a
score comparison**: an ineligible channel is never even visible to the selector, so no scoring
formula can ever make it win.

Deterministic, configuration-driven weighted scoring (`app.journey.smart-channel.weights.*` in
`application.yaml` — never hardcoded business numbers in Java):

```
score = sourceChannelMatch + customerPreferenceMatch + responseRate*weight + recency*weight + actionFit
```

- **Response history**: `CustomerChannelIdentity` gained simple `messagesSent`/`repliesReceived`/
  `lastMessageSentAt`/`lastReplyAt` counters (not a heavy interaction-log table). `messagesSent ==
  0` is treated as UNKNOWN and contributes zero — never coerced into a punishing "0% response
  rate." Counters are updated by `JourneyExecutionRunner` (on a successful dispatch, both `FIXED`
  and `SMART`) and `JourneyResponseListener`/`CustomerIdentityService` (on every inbound reply on
  that identity, regardless of whether a journey happens to be running).
- **Customer preference**: a new nullable `Customer.preferredChannel` boosts ranking among
  already-eligible candidates only — it can never override entitlement/consent, since the selector
  never sees an ineligible channel in the first place.
- **Action-type fit**: an optional `JourneyStep.actionHint` (`URGENT`→Voice, `VISUAL`→Instagram,
  `REMINDER`→WhatsApp) is a minor scoring bonus, never a hard requirement.
- **Cost-aware scoring is explicitly out of scope for V1** — this codebase has no reliable
  per-channel cost data source to weight against. An honest, documented limitation rather than a
  fabricated cost model.
- The winning channel's human-readable reasoning (e.g. "INSTAGRAM selected (score 8.5): source
  channel + 80% response rate; next best was WHATSAPP (score 0.5)") is persisted on
  `JourneyActionAttempt.selectionReason` and shown on the Journey Execution detail page.

### Scheduler recovery

`JourneyExecution` gained `processingStartedAt`, set atomically by the same `claimDue` UPDATE that
already claims a due execution. `JourneyScheduler` (the SAME bean, no second scheduler) runs a
recovery pass every poll interval: any row stuck in `PROCESSING` longer than
`app.journey.processing-timeout-minutes` (default 30) — almost certainly a crashed worker — is
marked `FAILED` with `endedReason = "PROCESSING_TIMEOUT_MANUAL_REVIEW"`. **Deliberately never
auto-retried**: whether the crashed worker's outbound action actually went out is genuinely
unknown, and blindly retrying risks a double-send.

### APIs

`GET /api/organizations/{id}/customers/{customerId}/timeline?page&size`,
`GET /api/organizations/{id}/journeys/executions/{executionId}/condition-evaluations`. Every
existing journey/customer endpoint is otherwise unchanged in shape (only additive fields on
`JourneyStepInput`/`JourneyStepResponse`/`JourneyActionAttemptResponse`).

### Frontend

The Journey Builder's step editor gained a business-friendly IF/THEN/ELSE condition builder
(dropdowns over the closed field/operator whitelist, branch targets selected by step number — no
raw JSON/JSONPath ever shown) and a Fixed/Smart channel-selection toggle (Smart mode shows an
allowed-channels checkbox set and a message-type hint instead of a single preferred-channel
dropdown). The Journey Execution detail page gained a "smart selection reasoning" column on the
channel-selection-history table and a new condition-evaluation trace table. The Customer 360 page
gained a paginated "Activity timeline" card merging conversations, leads, appointments, and
journey executions.

### Database

New migration `V32__journey_intelligence_upgrade.sql` — purely additive: nullable condition/
branch/channel-mode/action-hint columns on `journey_steps`, a nullable `customer_id` on
`conversations`/`appointments` (with a one-time, trusted-relationship-only backfill), nullable
`preferred_channel` on `customers`, response-history counters on `customer_channel_identities`, a
nullable `processing_started_at` on `journey_executions`, a nullable `selection_reason` on
`journey_action_attempts`, and one new table (`journey_condition_evaluations`). V1–V31 are never
modified.

### Known V1 limitations (documented honestly)

- Voice inbound customer-reply cancellation is still not wired — see the Phase Q section above;
  unchanged by this phase.
- The Customer 360 timeline does not include `CALL` (`VoiceSession`) activity or CRM/approval/
  channel-change events — `VoiceSession` has no `customerId` column, and those events would need a
  polymorphic join through Lead/Appointment; both judged too complex to add safely in this phase.
- Cost-aware scoring is not implemented in `SmartChannelSelector` — no reliable per-channel cost
  data source exists in this codebase yet.
- Relative datetime comparisons (e.g. "more than 2 days from now") are not supported by
  `ConditionEvaluator`'s datetime operators — only absolute ISO-8601 literals.
- ~~The Phase L evaluation-harness extension (dry-run journey test cases) was not implemented in
  this phase~~ — superseded by Phase Q1.1's Journey Evaluation Harness, below.

## Journey Evaluation Harness (Phase Q1.1)

Extends the existing Phase L evaluation platform (`Dataset → Cases → Runner → Real Agent Runtime
→ Scorer → PASS/FAIL → Trace`) so a journey scenario can be evaluated through the REAL Journey
Engine in safe dry-run mode — **no second evaluation engine, no second dry-run mechanism, no
redesign of the Journey Engine.** `EvaluationRunner` remains the sole entry point; `EvaluationCase`/
`EvaluationRun`/`EvaluationResult`/`EvaluationScorer` remain the sole model.

**Journey evaluations never perform a real WhatsApp send, Instagram send, voice call, email,
calendar booking, or CRM mutation — proven against the REAL Spring-wired `WhatsAppProvider`/
`InstagramProvider`/`OutboundCallService` beans in automated tests (never a mock of the journey
engine itself), not merely assumed.**

### Case model

`EvaluationCase.caseType` (`CHAT` — the untouched Phase L default — or `JOURNEY`) selects which
path `EvaluationRunner` sends the case through. A `JOURNEY` case adds a small set of typed,
optional fields — never a raw JSON blob — covering setup (`journeyId`, `triggerType`,
`testCustomerId` to reuse an already-prepared evaluation customer, `simulateCustomerReply`,
`maxJourneySteps`) and assertions (`expectedJourneyStarted`, `expectedJourneyStatus`,
`expectedStage`, `expectedStepOrder`, `expectedSelectedChannel`, `expectedConditionResult`,
`expectedSkippedReason`, `expectedNextStepOrder`, `expectedJourneyOutcome`).

### Execution: `JourneyEvaluationExecutor`

A focused delegate `EvaluationRunner` calls for `JOURNEY` cases — mirrors `JourneyActionExecutor`'s
role exactly (a helper, not a second engine):

1. **Setup** — a fresh, isolated `Customer` (WhatsApp + Voice identities, zero response history)
   scoped to the dataset's own organization, unless `testCustomerId` reuses an already-prepared one.
2. **Trigger** — fires the REAL `JourneyTriggerService#onTrustedEvent`, exactly like `LeadService`/
   `AppointmentService` already do in production, with one addition: `isEvaluation=true`, set
   atomically in the same write that creates the `JourneyExecution` row (see Safety below).
3. **Drive forward** — reuses `JourneyExecutionRepository#claimEvaluationDue` +
   `JourneyExecutionRunner#process(id, dryRun=true)` in a loop, mirroring `JourneyScheduler`'s own
   claim-then-process pattern synchronously. Stops at a terminal status, `maxJourneySteps`
   iterations, or a `WAIT` step correctly not yet due (a real, assertable state, never
   force-advanced).
4. **Score** — `EvaluationScorer#scoreJourney` checks every declared assertion against the REAL
   `JourneyExecution`/`JourneyActionAttempt`/`JourneyConditionEvaluation` rows the run produced —
   deterministic, no LLM judge, every failure collected (never short-circuited).

Condition branching, channel entitlement, and smart-channel selection are evaluated through the
exact same `ConditionEvaluator`/`ChannelEntitlementResolver`/`SmartChannelSelector` production
code — an evaluation case proves the real decision, never a simulated one.

### Dry-run safety — extending the existing mechanism, not inventing a new one

`ChatService#sendMessage(..., dryRun)` already simulated every tool's real side effect for Phase L.
Journey evaluation needed one more piece: a channel adapter's own outbound push happens OUTSIDE
`AgentRuntime`/tools entirely, so `ChatService`'s dry-run flag alone doesn't cover it.
`WhatsAppChatService`/`InstagramChatService#handleInboundMessage` gained a `dryRun` overload
(existing 4-arg callers unchanged) that threads it into `ChatService` as before AND skips
`WhatsAppOutboundDispatcher`/`InstagramOutboundDispatcher` entirely when `true`.
`JourneyActionExecutor#executeMakeCall` in dry-run mode never calls
`OutboundCallService#scheduleSystemTriggered` AT ALL — not even to write a flagged row — since a
real `OutboundCallSchedule` row would eventually be picked up and dialed for real by the
unmodified `OutboundCallScheduler`.

**A safety gap found via manual E2E, now fixed:** a `JourneyExecution` an evaluation creates is a
REAL, committed row in the same table the production `JourneyScheduler` polls every
`app.journey.scheduler.poll-interval-seconds`. The real scheduler could win a claim race against
the evaluation harness's own dry-run-aware claim and process an evaluation execution for REAL
(non-dry-run) — automated `@Transactional` tests never surfaced this because the row is invisible
to the scheduler's separate connection until the test's (never-committed) transaction would
commit. Fixed with a new `journey_executions.is_evaluation` column, set atomically at creation
time: `claimDue` (the real scheduler's claim) now structurally excludes it; a new
`claimEvaluationDue` requires it. Neither claim path can ever touch the other's rows.

### Replay

`POST .../evaluations/runs/{runId}/results/{resultId}/replay` re-executes ONE case (never the
whole dataset) through the exact same dry-run path, producing a brand-new, independently-scored
`EvaluationResult` under a brand-new `EvaluationRun` of size 1 — the original run/result is never
mutated. Works for both case types.

### Trace / outcome linkage

`EvaluationResult.journeyExecutionId` (alongside the existing `traceId`, used by `CHAT` cases)
links a `JOURNEY` case's result straight to the real Journey Execution detail page — the
condition/trigger machinery itself produces no `AgentTrace` (see `JourneyExecutionRunner`'s own
Javadoc on why a second trace hierarchy was never built for it); a `SEND_MESSAGE` step's own
dispatch does produce a real trace via `ChatService`, but per-step trace linkage is out of scope
for V1.

### APIs

`POST .../evaluations/datasets/{id}/cases` accepts every field above (all optional/nullable,
`caseType` defaults to `CHAT`) — no new endpoint just because a case is a journey.
`POST .../evaluations/runs/{runId}/results/{resultId}/replay` is the one new endpoint (section 18).

### Frontend

The existing Evaluation Lab's case form gained a Chat/Journey type toggle; Journey mode shows
journey/trigger selects and a handful of expectation fields instead of the chat-specific ones. The
results table shows a "View journey" link (alongside the existing "View trace" link) and a
"Replay" button. No second Evaluation Lab.

### Database

New migrations `V33__journey_evaluation_harness.sql` (additive columns on `evaluation_cases`/
`evaluation_results`) and `V34__journey_evaluation_execution_isolation.sql` (the `is_evaluation`
safety column above). V1–V32 are never modified.

### Known V1 limitations (documented honestly)

- `JourneyTriggerService`'s per-organization/per-journey active-execution ceilings
  (`countByOrganizationIdAndStatusIn`/`countByJourneyIdAndStatusIn`) count evaluation executions
  toward the same limits as production ones — not separated out. Low real risk in practice since
  evaluation executions are driven synchronously to completion (they don't linger as "active"),
  but a heavy evaluation workload could in principle compete with production journey capacity.
- No relative datetime literals, no cost-aware scoring, no CRM/approval/channel-change timeline
  events — all inherited, unchanged limitations from Phase Q1 above.
- A `SEND_MESSAGE` step's real chat turn (memory/RAG/tools/LLM) still requires a working LLM
  provider to complete successfully in a genuinely realistic way; only `ChatService`'s existing
  `dryRun` flag protects against real tool side effects during that turn, exactly as it already
  did for Phase L's `CHAT` cases.

## Client UI + Admin UI Separation (Phase R1)

> **Superseded in part by Phase R1.1** (see the section below): as of R1.1, which UI mode a user
> gets is decided purely by the new, separate `platformRole` (`ADMIN`/`CLIENT`) field — **not** by
> `ORGANIZATION_MANAGE` as described in "Who gets which mode" / "How a mode is resolved" below, and
> the mode switcher those sections describe **has been removed entirely**. Everything else in this
> section (navigation relabeling, terminology, route-hiding mechanics, per-page changes) is still
> accurate as the shape of the Client/Admin UI split; only *who is assigned which mode, and whether
> a user can switch* changed. Read this section for the UI split's shape, and Phase R1.1 for how
> mode assignment actually works today.

The same dashboard application now serves two role/permission-aware experiences from the exact
same routes, auth, and backend APIs: a simplified **Client UI** for day-to-day business use, and
the full **Admin UI** for configuration/engineering work. This is presentation-layer separation
only — same JWT/session behavior, same organization membership, same tenant isolation, same
`OrganizationMembershipService.requirePermission` authorization model as every other phase. The
frontend is never the security boundary: every capability this phase hides or shows is re-checked
independently by the backend regardless of which UI mode is active.

### Who gets which mode *(historical — see Phase R1.1)*

Admin UI eligibility was originally defined by one real permission, **`ORGANIZATION_MANAGE`** — not
by the role name `"ADMIN"`. A user with that permission defaulted to Admin UI and could switch to
Client UI (and back) via a mode switcher in the sidebar, shown only to users eligible for both. As
of Phase R1.1, this entire model is gone: there is no switcher, and `ORGANIZATION_MANAGE` no longer
has any bearing on UI mode at all — see "Platform Roles + Admin-Controlled Client Onboarding
(Phase R1.1)" below for the current, permanent model.

### How a mode is resolved *(historical — see Phase R1.1)*

Originally backed by a new, minimal, read-only endpoint — `GET
/api/organizations/{organizationId}/members/me` — which returned the caller's own organization role
and resolved permission-code list. That endpoint still exists and is still used (for organization-
scoped `roleName`/`permissions`/`hasPermission`, which remain genuinely necessary for in-organization
authorization decisions — e.g. whether a Team member can assign the OWNER role to someone else) —
but it is **no longer what decides UI mode**. `UiModeContext.mode` is now derived purely from
`platformRole`, sourced from `GET /api/auth/me` (see Phase R1.1 below), which is a global,
per-user, not-per-organization value.

`UiModeContext` (`frontend/src/context/UiModeContext.tsx`) still calls `.../members/me` once per
organization (mounted in `DashboardLayout` above both `Sidebar` and the routed page content), and
still re-resolves it automatically whenever the route's `:organizationId` changes — but that call
now only ever affects `roleName`/`permissions`/`hasPermission`, never `mode`.

### Navigation

`Sidebar` shows a simplified, relabeled Client surface (Agents → "AI Employees", Knowledge Bases →
"Business Knowledge", Journeys → "Follow-ups & Automations", Analytics → "Results", Traces →
"Activity", Approvals → "Pending Actions") pointing at the exact same routes as Admin — only the
label changes, never the route or the underlying API. Evaluations and raw Usage are omitted from
Client nav entirely (an engineering/billing-ops concern with no Client-relevant action). Admin UI
is the full, unchanged surface, just grouped into sections (Build/Operate/Engineering/Business) for
scannability. There is no dedicated Leads or Appointments page in this product yet (see "Known
limitations" below), so the Client nav's Work group covers AI Employees, Business Knowledge,
Customers, Conversations, Calls, and Pending Actions — everything that currently exists.

### Route protection

Two independent frontend-only guards, layered on top of the backend's own authorization (which is
what actually enforces everything — see "Security" below):

- **`RequirePermission`** blocks a route when the caller lacks a specific permission that genuinely
  differs between roles: `/agents/new` (`AGENT_MANAGE`) and `/journeys/new` / `/journeys/:journeyId`
  (`JOURNEY_MANAGE`) — the two `*_MANAGE`-gated create/edit surfaces with no read-only counterpart.
  Redirects to the organization overview.
- **`RequireAdminMode`** blocks `/traces*` and `/evaluations*` whenever the CURRENT UI MODE is
  Client, regardless of permission — necessary because `TRACE_VIEW`/`EVALUATION_VIEW` are granted
  to every system role including VIEWER, so a permission check alone would never hide these
  engineering surfaces from Client mode. This is still purely a presentation decision: a direct API
  call to `GET /api/organizations/{id}/traces` or `/evaluations` succeeds exactly as it always has,
  gated only by the real `TRACE_VIEW`/`EVALUATION_VIEW` permission the backend independently checks.
  As of Phase R1.1, "the current UI mode" here means `platformRole`, not `ORGANIZATION_MANAGE` — a
  CLIENT who owns their organization (and thus holds every organization permission, including
  `TRACE_VIEW`) is still blocked, same as before, just for a different underlying reason.
- **`RequirePlatformAdmin`** (Phase R1.1) blocks the entire `/admin/clients*` route tree from
  anyone whose `platformRole` isn't `ADMIN`, redirecting to `/`. Same "frontend is not the boundary"
  caveat applies: every `/api/admin/clients/**` call independently re-checks `platformRole == ADMIN`
  server-side in `ClientOnboardingService`.

Both guards render nothing while the caller's permission/mode is still loading (never a flash of
content the user may not be allowed to see), and both are exercised by direct-URL-style tests
(`RequirePermission.test.tsx`, `RequireAdminMode.test.tsx`).

### Plan-aware navigation

`BillingResponse` was extended with `whatsappEnabled`/`instagramEnabled`/`voiceEnabled`/
`journeyAutomationEnabled` — data that already existed in `PlanLimits` server-side but was never
surfaced in the response DTO. `Sidebar` and `ClientChannelsTab` both read it (reusing the existing
`GET .../billing` endpoint, no new endpoint, no migration) to show "Not included in your plan"
instead of either hiding the capability outright or pretending it's available: Client-mode "Calls"
renders as an inert row with that label instead of a link when the plan lacks Voice, and
`ClientChannelsTab` shows the same treatment per-channel. The underlying connect/schedule
endpoints were already independently plan-gated server-side (`PlanLimitService.requireCapability`)
before this phase; this only makes that fact visible in the UI instead of letting a user discover
it via a failed request.

### Settings tabs

`OrganizationSettingsPage`: Client mode shows General / Team / **Channels** / Billing; Quota,
Integrations, and Guardrails (engineering/config concerns) stay Admin-only tabs. This hides tabs,
not capability — read access inside the hidden tabs was already open to any active member before
this phase (e.g. every `*ConnectionService.getStatus`), and write controls were already gated on
`ORGANIZATION_MANAGE` via the pre-existing `canManage` flag, which this phase also refactored off a
fragile `currentUserRole === 'OWNER' || 'ADMIN'` string check onto the same permission-based
`UiModeContext` mechanism everything else in this phase uses. The new **Channels** tab
(`ClientChannelsTab`) gives Client mode a business-friendly view: WhatsApp/Instagram/Voice/
Calendar/CRM status as Connected / Not connected / Not included in your plan, with a
"Connect"/"Manage" action (shown only to `ORGANIZATION_MANAGE` holders). As of Phase R1.1, "Manage"
expands the real, unmodified `*IntegrationTab` OAuth form **inline within the Client UI itself**
rather than switching to Admin mode — there is no longer an Admin mode for a CLIENT to switch to
(the mode switcher was removed), and a CLIENT who owns their own organization must still be able to
connect their own channels. This reuses the exact same integration components/OAuth flows Admin
mode uses, 100% unchanged; only where they render changed.

### Add Member

The Team tab's member list had no working way to add someone: `AddMemberRequest` has always
required the target's numeric platform user id, which an inviting admin has no way to discover
from an email address, and no roles-listing endpoint existed anywhere in this API, so the role
picker could only offer roles it happened to already see in use in that organization (useless for
a brand-new org inviting its first MEMBER or VIEWER). Two small, additive endpoints close this —
`GET /api/organizations/{id}/roles` (any active member; the four seeded system roles, needed
because their UUIDs were otherwise only discoverable via an existing member who already held one)
and `GET /api/organizations/{id}/members/lookup?email=...` (gated on `MEMBER_MANAGE`, the same
permission `addMember` itself requires; resolves an email to the numeric id via the already-existing
`UserRepository.findByEmail`) — neither is a new authentication system: no tokens, no invitation
email, no public registration path. "Add member" now asks for an email and a role (OWNER hidden
from the picker unless the caller holds `ORGANIZATION_DELETE`, mirroring the same escalation rule
`OrganizationService` already enforced server-side), looks the email up, then calls the existing
`addMember` with the resolved id. A 404 from the lookup step shows "No account found with that
email address. Ask them to create an account first, then try again." rather than the backend's
generic not-found message — the person being invited must already have registered.

### Dashboard, Agent UI, Conversations, Calls, Journeys, Knowledge

- **`DashboardOverviewPage`**: Client mode relabels "Agents" → "AI Employees", hides the raw slug
  and the raw monthly request/token quota stat cards (an engineering/billing-ops concern) rather
  than fabricating a business-metric replacement no backend data currently supports.
- **`AgentListPage`**: Client mode hides the raw Provider/Model columns; "AI Employees" framing.
- **`AgentDetailPage`**: Client tabs are Overview, Knowledge, Actions (Tools), Safety (Guardrails),
  Performance (Usage), Activity (Conversations) — Configuration (raw system prompt/temperature),
  Model Routing, Memory, and Widget stay Admin-only. Overview hides Provider/Model/Max
  tokens/Model routing mode, showing only "AI model: Automatic/Fixed" per this phase's explicit
  instruction. `AgentToolsTab` (relabeled "Actions") already used business-friendly display names
  (`displayName`/`category`/`riskLevel`) with no raw tool schema or class name exposure; the one
  real gap — a raw-JSON configuration fallback for any tool without a purpose-built form — is now
  hidden in Client mode, leaving only the one tool (`check_availability`) with an already
  business-friendly (timezone/hours/days) configuration form. `AgentGuardrailsTab` (relabeled
  "Safety") needed no changes at all: it was already plain-language ("Redact automatically",
  "Require human approval before ANY tool runs") with zero policy-engine internals.
- **`ConversationsTable`/`ConversationListPage`/`ConversationDetailPage`**: `ConversationSummaryResponse`/
  `ConversationDetailResponse` were extended with `channel` and `customerId` — both already existed
  on the `Conversation` entity, just never surfaced. Client mode now shows Channel + a "View
  customer" link (or "Website visitor" for an anonymous WEB visitor) instead of a raw conversation
  UUID, and resolves the Agent column to a name instead of a raw id.
- **`VoiceSessionsTable`/`CallsListPage`**: Client mode adds Agent (by name) and Outcome columns —
  both already existed in `VoiceSessionResponse`, just unrendered — and drops the more technical
  "Experience" (real-time vs. standard call architecture) column.
- **`JourneysListPage`**: already business-readable (name, trigger, step count, status) — no
  changes needed.
- **`JourneyExecutionsPage`**: Client mode hides the "Next run" (scheduler) column.
- **`JourneyExecutionDetailPage`**: Client mode hides "Next run"/"Expires" (scheduler internals)
  and the entire "Condition evaluations" table (raw condition-DSL field/operator/value — Phase Q1's
  condition system) and simplifies "Channel selection history" to Channel/Outcome/When, dropping
  Decision/Why/Fallback-tried/Smart-selection-reasoning (real-time channel-selection processing
  detail). Admin mode is entirely unchanged.
- **`KnowledgeBaseListPage`/`KnowledgeBaseDetailPage`**: relabeled "Business Knowledge" in Client
  mode; the list page needed no other changes (already just name/description/date). The detail
  page hides the "Chunks" column (an embedding-adjacent internal) and replaces a failed document's
  raw `processingError` message with a generic "This document needs attention." in Client mode,
  matching this phase's own good/bad error-message example.

### Already safe by design (no changes needed)

`ApprovalsListPage`, `CustomerProfilePage`, `AnalyticsPage`, and `BillingTab` were all reviewed
against this phase's "hide provider internals / policy internals / raw tool arguments / raw plan
enum names / raw Stripe ids" requirements and already met the bar, by design, from the phases that
built them: `ApprovalSummaryResponse` deliberately omits raw tool arguments in favor of a
pre-sanitized `argumentsSummary` (see "Human Approval integration" above); Customer 360 was built
as "aggregated, never a raw conversation dump"; Outcome Analytics already reports business metrics
(conversations, qualified leads, appointments, AI cost, funnel) with no raw LLM routing detail;
`BillingTab` already maps every `BillingPlan`/`SubscriptionStatus` enum through a label table
(`FREE` → "Free", never shown raw) and never renders a Stripe id — `portalUrl`/`checkoutUrl` are
only ever used as redirect targets. All five `*ConnectionResponse` DTOs (WhatsApp/Instagram/
Voice/Calendar/CRM) already carry an explicit "never carries an access token" Javadoc contract from
the phases that introduced them. No page-content changes were needed anywhere in this list.

### Terminology

| Backend/Admin term | Client-mode label |
|---|---|
| Agents | AI Employees |
| Knowledge Bases | Business Knowledge |
| Tools | Actions |
| Guardrails | Safety |
| Journeys | Follow-ups & Automations |
| Analytics | Results |
| Traces | Activity (blocked outright, see Route protection) |
| Evaluations | *(hidden entirely)* |
| Model Routing | *(hidden; Overview shows only "AI model: Automatic/Fixed")* |
| Approvals | Pending Actions |
| Conversations (agent tab) | Activity |
| Usage (agent tab) | Performance |

Every substitution is UI-layer only (a rendered label) — no backend field, DTO property, enum
value, or API path was ever renamed.

### Empty, error, and loading states

Existing empty states across Approvals, Customers, Knowledge Bases, and Conversations were already
actionable and non-technical ("Customers appear here once a lead is captured on any connected
channel", "No approvals — nothing is waiting for review right now") — reused unchanged. New
Client-mode-aware empty/description copy was added to `AgentListPage`, `DashboardOverviewPage`, and
`ConversationListPage`. Error messages already flow through the app-wide `toFriendlyError` utility,
which was already extracting only the backend's own safe message/field errors, never a stack trace
or exception class name — confirmed unaffected by this phase's changes. `KnowledgeBaseDetailPage`
was the one place a raw backend error string (`processingError`, a document-parsing failure detail)
reached the DOM directly; Client mode now shows "This document needs attention." instead. Every new
async section (`ClientChannelsTab`, the extended tables) reuses the existing `useAsync`/
`AsyncBoundary` loading-state pattern — no bespoke spinners, no blank screens.

### Organization switching

`UiModeContext` is mounted in `DashboardLayout` keyed by the resolved `organizationId` (route param,
falling back to the user's first organization on the org-less `/organizations` list route, mirroring
`Sidebar`'s own existing fallback) and re-fetches `GET .../members/me` whenever that id changes —
proven by `UiModeContext.test.tsx`'s org-switch test. As of Phase R1.1, an organization switch
re-resolves `roleName`/`permissions`/`canAccessAdmin` (organization-scoped, and genuinely different
per organization) but **never** `mode` — `mode` is `platformRole`-derived and fixed for the whole
session regardless of which organization is active; this is the same test file's key regression
case (a CLIENT who is OWNER of one organization and VIEWER of another is in Client mode for both).
`Sidebar`'s billing fetch (for plan-aware nav) is independently keyed on the same id, so it never
shows a previous organization's plan capabilities either.

### Known limitations (documented honestly)

- **No standalone Leads or Appointments page exists in this product** — Client nav's Work group
  covers every page that does exist (AI Employees, Business Knowledge, Customers, Conversations,
  Calls, Pending Actions); building new Leads/Appointments list pages would be new frontend surface
  area beyond this phase's "navigation, access, grouping, mode separation" scope, not a
  simplification of an existing page.
- **`JourneysListPage` links a journey's name to `JourneyFormPage`**, the same component used for
  both create and edit — there is no separate read-only "view this journey's definition" page in
  this product. Since that route is gated on `JOURNEY_MANAGE`, a Client-mode user with only
  `JOURNEY_VIEW` (e.g. a `MEMBER`) sees journeys listed but cannot open one to inspect its steps —
  an accurate reflection of a real gap in the underlying product.
- **`/calls`'s "Schedule a call" form is not route-blocked when the plan lacks Voice** — `Sidebar`
  and `ClientChannelsTab` both surface "Not included in your plan" prominently before a user would
  reach it, and the underlying `voiceApi.callNow`/`scheduleCall` calls are independently rejected
  server-side by the pre-existing `PlanLimitService.requireCapability(VOICE)` check either way, but
  the route itself renders regardless of plan (matching the pre-existing Admin `VoiceIntegrationTab`,
  which has the same characteristic and was out of scope to change).
- **`/usage` has no route guard** — it is absent from Client nav but not blocked by direct URL,
  unlike Traces/Evaluations. Judged lower-risk (the same quota numbers already shown, in less
  detail, on the Admin Overview) and was not named as a required block in this phase's spec.
- **`PlanCatalogEntry`/`PlanCatalogEntryResponse`** (the plan-comparison table in `BillingTab`)
  were deliberately left unextended with the four new capability flags — only the per-organization
  `BillingResponse` needed them for plan-aware navigation; extending the catalog too was out of
  scope for this phase.
- **No interactive manual browser verification was performed** — no browser-automation tool is
  available in this environment. The verification in this phase is real component/integration-level
  testing (rendering the actual page components with real child components and asserting on their
  output), not a substitute for clicking through a live browser session.

## Platform Roles + Admin-Controlled Client Onboarding (Phase R1.1)

Phase R1's `ORGANIZATION_MANAGE`-based mode resolution (above) was explicitly a stopgap, not the
final product model: it let a business's own OWNER end up in "Admin mode" for their own
organization, which is backwards — a client business should never see engineering/platform
internals, no matter how much control they have over their own org. This phase replaces mode
resolution with a permanent, minimal, server-authoritative model with exactly two platform-level
experiences, and adds the onboarding flow that gets a real client into one of them.

### `PlatformRole`: the only thing that decides UI mode

`PlatformRole` (`com.aiagent.platform.auth.PlatformRole`) is a two-value enum: `ADMIN` (the
platform owner/implementation team — full configuration access, manages client onboarding) or
`CLIENT` (a business customer — sees only the business-facing UI). It lives on `User` as a plain,
server-set column (`users.platform_role`, `NOT NULL DEFAULT 'CLIENT'`, added by `V35`), is returned
to the frontend only via `GET /api/auth/me`, and is never accepted as input on any public endpoint —
`RegisterRequest` has no `role`/`platformRole` field, so every normal signup is `CLIENT`, full stop.

**This is a completely different concept from organization role/permissions**
(`OrganizationMembershipService`, `ORGANIZATION_MANAGE`, the `OWNER`/`ADMIN`/`MEMBER`/`VIEWER`
system roles from earlier phases), which continue to exist unchanged and still govern in-organization
authorization (who can invite teammates, delete the org, manage billing, etc.). The two are
deliberately never conflated:

- **Platform role** answers "which product experience does this person get" — decided once, by an
  ADMIN, at account creation, and readable but never writable by the account holder.
- **Organization role** answers "what can this person do inside this specific organization" — and a
  CLIENT can freely be `OWNER` of their own organization (in fact, every onboarded client is) without
  that making them a platform ADMIN. This is the phase's own key regression case, and is covered by
  `UiModeContext.test.tsx` and `Sidebar.test.tsx` ("a CLIENT who is OWNER of their own organization
  still gets client mode").

`AuthenticatedUser.getPlatformRole()`/`.isPlatformAdmin()` read straight through to the underlying
`User` entity, which `CustomUserDetailsService` reloads fresh from the database on every request (via
the JWT filter) — a platform-role change takes effect on the caller's very next request, never
cached in the JWT itself (`PlatformRoleTest`).

### There is no mode switcher, and no mode-choice prompt

The Phase R1 mode switcher has been **removed entirely** — there is no normal dual-mode user.
`UiModeContext.mode` is now simply `platformRole === 'ADMIN' ? 'admin' : 'client'`: fixed for the
whole session, identical across every organization the user belongs to, with no `setMode` of any
kind anywhere in the frontend. After login, `RootRedirect` sends an ADMIN straight to `/admin/clients`
and a CLIENT straight into their own organization (or the organization list, if they somehow have
none) — there is no "choose Client or Admin" screen for anyone.

An ADMIN may still open a specific client's organization to work inside it (see "Open Client"
below), but this is a *navigation* action, not a mode switch — the ADMIN's own `platformRole` never
changes, and a future "view as client" / impersonation feature (explicitly out of scope for this
phase) would need to be a separate, audited, temporary, ADMIN-only capability.

### Admin-controlled client onboarding

There is no self-service path to becoming a CLIENT of a *managed* business (a normal `/register`
signup just creates a `CLIENT` user with no organization, same as before this phase) — onboarding an
actual client business is always ADMIN-initiated:

1. An ADMIN fills in **Add client** (`/admin/clients`) with just a **business name** and the
   **client's email** — `CreateClientRequest` deliberately carries no role/platform-role field of
   any kind, so this path can never create anything but a `CLIENT`.
2. `ClientOnboardingService.createClient` creates a bare organization shell
   (`OrganizationService.createOrganizationShell`), refuses the request outright if that email
   already belongs to a registered user (see "Security notes" below), and creates a
   `ClientInvitation` — a secure random token (`TokenGenerator`, the same generator password-reset
   uses), stored **hashed only** (`TokenHasher.sha256`, SHA-256, never the raw token), time-limited
   (`client-invitation.expiration-minutes`, default 7 days), single-use. The raw token is handed
   only to `ClientInvitationEmailSender` — never returned by any API response, never logged.
3. The client opens their invitation email (or, with no SMTP configured — the app still boots fine
   without one — a local/dev log line, printed by `LoggingClientInvitationEmailSender`,
   `@Profile("!prod")`), lands on `/accept-invitation?token=...`, and sets **their own** password —
   `POST /api/auth/invitations/accept` hashes it through the exact same `PasswordEncoder` every other
   account uses. **The inviting ADMIN never sees or sets this password, at any point.**
4. Their account activates (`platformRole = CLIENT`, a real `OrganizationMember` row with the
   organization's `OWNER` role) and they log in directly into the Client Dashboard — no separate
   activation step, no mode choice.

The full round trip (create → accept → log in → confirm `platformRole == CLIENT` and organization
`OWNER`) is exercised end-to-end in `ClientOnboardingApiTest`, driving the real controllers/security
filters/database via Spring MockMvc — the same layer a real HTTP client would hit.

### Security notes

- **Invitation tokens**: random (`TokenGenerator`, URL-safe, high-entropy), hashed at rest, checked
  for pending state (`consumedAt == null && canceledAt == null && expiresAt.isAfter(now)`) on every
  acceptance attempt. Expiry, replay (reusing an already-consumed token), and an unknown/garbage
  token are all rejected with the exact same generic message (`InvalidInvitationTokenException`) —
  deliberately indistinguishable, so a failed attempt can't be used to probe which failure mode
  applies. Covered by `ClientInvitationSecurityTest` (expiry, replay-after-consumption, wrong/garbage
  token, cross-tenant token use, and the never-exposed-via-API property, among others).
- **An ADMIN can never create another ADMIN through client onboarding** — `CreateClientRequest` has
  no field for it, and `createClient`/`acceptInvitation` both hardcode `PlatformRole.CLIENT`. There
  is, by design, **no API of any kind that sets `platformRole` to `ADMIN`** — see "Bootstrapping the
  first ADMIN" below for the one mechanism that exists.
- **A CLIENT cannot call any `/api/admin/clients/**` endpoint** — every method on
  `ClientOnboardingService` re-checks `platformRole == ADMIN` itself
  (`requirePlatformAdmin`), independent of `OrganizationMembershipService`'s checks, and independent
  of whether the frontend ever rendered a link to the route. `PlatformAccessDeniedException` → 403.
- **An already-registered email can't be "reused" via a fresh invitation** — `createClient` and
  `acceptInvitation` both refuse if `userRepository.existsByEmail(...)` is already true. Without
  this check, an ADMIN could effectively force a password change on a stranger's existing account
  simply by inviting their email; a person who already has an account must instead be added to an
  organization through the pre-existing Team "Add member" (email-lookup) flow, which requires them to
  already control that email's account.
- **Team management is unaffected** — adding someone via the existing "Add member" flow only ever
  assigns an *organization* role; it has no way to touch `platformRole`, and organization `ADMIN` (a
  role name reused from before this phase existed) is not, and has never been, the same thing as
  platform `ADMIN`.

### Bootstrapping the first ADMIN

There is deliberately no API endpoint that creates or promotes an ADMIN. The only mechanism is
`PlatformAdminBootstrapRunner`, an `ApplicationRunner` that reads `app.platform-admin.bootstrap-email`
(env var `PLATFORM_ADMIN_BOOTSTRAP_EMAIL`, default empty/no-op) at startup and promotes an
**already-registered** user with that email to `ADMIN` if they aren't already — it never creates a
user, and does nothing if the variable is unset or no matching user exists yet. To create the very
first platform ADMIN: register a normal account through `/register` with the intended admin's email,
set `PLATFORM_ADMIN_BOOTSTRAP_EMAIL` to that email, and restart the app once; the promotion is
idempotent, so leaving the variable set is harmless on subsequent restarts. This is never exposed in
any UI and requires deploy-level (environment variable) access, not application-level access.

### Database migration and backfill

`V35__add_platform_role_and_client_invitations.sql` (additive only — V1-V34 untouched, checksums
unchanged): adds `users.platform_role VARCHAR(20) NOT NULL DEFAULT 'CLIENT'` and a new
`client_invitations` table (`email`, `organization_id` FK, `role_id` FK, `invited_by_user_id` FK,
`token_hash` unique, `expires_at`, `consumed_at`, `canceled_at`, `created_at`, indexed on `email` and
`organization_id`). The `DEFAULT 'CLIENT'` on the new column *is* the backfill strategy — every
pre-existing user (regardless of their organization role, including existing organization OWNERs)
becomes `CLIENT` automatically on migration, and the one real platform administrator is promoted
afterward via the bootstrap mechanism above, never automatically.

### Admin Clients UI

`/admin/clients` (`ClientsListPage`) lists every client organization with its invitation status
(Invited / Active / Invitation expired / Invitation canceled / No invitation), client email, plan,
and AI Employee count, plus an **Add client** action. `/admin/clients/:organizationId`
(`ClientDetailPage`) shows business name, status, client email, plan, AI Employee count, invited-at
date, and WhatsApp/Instagram/Voice connection status, with **Open Client** / **Configure AI** /
**Manage billing** actions that navigate the ADMIN's own session into the organization's existing
routes (`/organizations/:id`, `/organizations/:id/agents`, `/organizations/:id/settings`) — never a
credential switch or impersonation of any kind. Both pages are gated by `RequirePlatformAdmin`
(frontend convenience only; the backend is the real boundary, see "Security notes" above).

### Remaining limitations (documented honestly)

- **"Open Client" only works for organizations the ADMIN personally created.** `createClient` adds
  the creating ADMIN as a real `OrganizationMember` (org-scoped `ADMIN` role) of the new organization
  specifically so "Open Client" works at all — every organization-scoped route/API in this codebase
  requires an actual membership row via `OrganizationMembershipService.getActiveMembership`, and this
  phase deliberately did not modify that foundational, heavily-relied-on method to add a
  platform-role bypass (judged a smaller, safer change than touching code nearly every endpoint in
  the app depends on). A second platform ADMIN, or an ADMIN opening a client organization that
  predates this phase, will not automatically have access to it and needs to be added the same way
  any team member would be (existing Team "Add member" flow).
- **`CreateClientRequest` is intentionally smaller than the form sketched in this phase's own
  spec** — it carries only `businessName` and `email`, not Industry/Contact Name/Plan/channel
  capability fields. Those fields have no corresponding backend concept to persist them against yet
  (`Organization` has no industry/contact-name column, and plan is a `BillingPlan` chosen at
  checkout, not at onboarding); adding them would mean new schema and business logic beyond this
  phase's "architecture and access separation" scope. Business name and client email are the two
  fields actually required to create an organization and send an invitation.
- **No interactive manual browser verification was performed** — same limitation as Phase R1: no
  browser-automation tool is available in this environment. Verification here is real HTTP-level
  testing via Spring MockMvc (`ClientOnboardingApiTest`'s full create → accept → log in round trip
  runs through the actual controllers, security filters, and a real Postgres-backed database — the
  same layer a raw HTTP client would hit) plus component-level frontend tests, not a substitute for
  a live browser session.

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
