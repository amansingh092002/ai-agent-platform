-- Knowledge Base + RAG phase: lets an organization attach documents to a KnowledgeBase and
-- attach one or more KnowledgeBases to an Agent, so chat retrieval can ground answers in that
-- content. Vector storage is PostgreSQL + pgvector -- the simplest production-compatible choice
-- given Postgres is already this system's sole datastore, and it keeps the tenant boundary
-- (organization_id/knowledge_base_id) a first-class part of the same WHERE clause the
-- similarity search itself runs under, rather than a second system to keep in sync.
--
-- PRODUCTION REQUIREMENT: the pgvector extension must be available on the Postgres server this
-- application connects to (`CREATE EXTENSION vector` must succeed). Most managed Postgres
-- providers (RDS, Cloud SQL, Supabase, Neon, ...) support this out of the box; a self-hosted
-- server needs the `pgvector` package installed alongside Postgres itself. Local development and
-- CI now use a Postgres image/installation with pgvector present -- see README.md and
-- docker-compose.yml/.github/workflows/ci.yml.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE knowledge_bases (
    id              UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    name            VARCHAR(150) NOT NULL,
    description     VARCHAR(1000),
    created_at      TIMESTAMP NOT NULL,
    updated_at      TIMESTAMP NOT NULL,
    CONSTRAINT fk_knowledge_bases_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE CASCADE
);
-- CASCADE matches agents/conversations: a knowledge base has no standalone value once its
-- organization is hard-deleted. Organization ARCHIVAL (a status change, never a DELETE) leaves
-- this untouched, exactly like agents.

CREATE INDEX idx_knowledge_bases_organization_id ON knowledge_bases (organization_id);

CREATE TABLE knowledge_documents (
    id                UUID PRIMARY KEY,
    knowledge_base_id UUID NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    content_type      VARCHAR(100) NOT NULL,
    file_size         BIGINT NOT NULL,
    storage_key       VARCHAR(500) NOT NULL,
    checksum          VARCHAR(64) NOT NULL,
    status            VARCHAR(30) NOT NULL,
    processing_error  VARCHAR(1000),
    chunk_count       INTEGER NOT NULL DEFAULT 0,
    created_at        TIMESTAMP NOT NULL,
    updated_at        TIMESTAMP NOT NULL,
    CONSTRAINT fk_knowledge_documents_knowledge_base FOREIGN KEY (knowledge_base_id)
        REFERENCES knowledge_bases (id) ON DELETE CASCADE
);
-- original_filename is never trusted as a filesystem path (see LocalDocumentStorage): it is
-- display-only, and storage_key is the server-generated, opaque handle actually used to read/
-- write the underlying file. checksum (SHA-256 of the raw uploaded bytes) is what duplicate-
-- upload detection is keyed on -- see idx_knowledge_documents_checksum below. processing_error
-- is always a short, safe, human-readable summary -- never a raw stack trace (see
-- KnowledgeDocumentService).

CREATE INDEX idx_knowledge_documents_knowledge_base_id ON knowledge_documents (knowledge_base_id);
CREATE INDEX idx_knowledge_documents_checksum ON knowledge_documents (knowledge_base_id, checksum);

CREATE TABLE document_chunks (
    id                UUID PRIMARY KEY,
    document_id       UUID NOT NULL,
    -- Denormalized, matching conversations.organization_id's established reasoning: the
    -- retrieval query filters directly on these two columns without an extra join back through
    -- knowledge_documents/knowledge_bases, and this is also what makes the tenant boundary a
    -- literal part of the similarity-search WHERE clause itself (see RetrievalService) rather
    -- than something applied only after loading rows into memory.
    knowledge_base_id UUID NOT NULL,
    organization_id   UUID NOT NULL,
    chunk_index       INTEGER NOT NULL,
    content           TEXT NOT NULL,
    token_count       INTEGER NOT NULL,
    page_number       INTEGER,
    -- 1536 dimensions matches OpenAiEmbeddingProvider (text-embedding-3-small) and
    -- LocalDeterministicEmbeddingProvider alike -- see EmbeddingProvider.DIMENSIONS. Changing
    -- embedding model/dimensionality later requires a new migration (ALTER COLUMN ... TYPE
    -- vector(N)) and re-embedding every existing chunk; this column is deliberately NOT mapped
    -- via JPA (Hibernate has no native pgvector type) -- see VectorSearchRepository, which is the
    -- only component that ever reads or writes it, via native SQL.
    embedding         vector(1536),
    created_at        TIMESTAMP NOT NULL,
    CONSTRAINT fk_document_chunks_document FOREIGN KEY (document_id)
        REFERENCES knowledge_documents (id) ON DELETE CASCADE
);

CREATE INDEX idx_document_chunks_document_id ON document_chunks (document_id);
-- Composite, tenant-first index backing the retrieval query's WHERE organization_id = ? AND
-- knowledge_base_id IN (...) filter -- same "index the columns you filter on before the vector
-- operator" principle pgvector's own docs recommend for filtered ANN search.
CREATE INDEX idx_document_chunks_org_kb ON document_chunks (organization_id, knowledge_base_id);
-- HNSW over ivfflat: unlike ivfflat, HNSW needs no representative data present at CREATE INDEX
-- time to be effective (ivfflat's "lists" parameter is tuned against existing row counts), which
-- matters here since this index is created against an empty table on a fresh install.
CREATE INDEX idx_document_chunks_embedding_hnsw ON document_chunks USING hnsw (embedding vector_cosine_ops);

CREATE TABLE agent_knowledge_bases (
    agent_id          UUID NOT NULL,
    knowledge_base_id UUID NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    PRIMARY KEY (agent_id, knowledge_base_id),
    CONSTRAINT fk_agent_knowledge_bases_agent FOREIGN KEY (agent_id)
        REFERENCES agents (id) ON DELETE CASCADE,
    CONSTRAINT fk_agent_knowledge_bases_knowledge_base FOREIGN KEY (knowledge_base_id)
        REFERENCES knowledge_bases (id) ON DELETE CASCADE
);
-- A plain many-to-many join table (no extra attributes yet) -- one agent may use multiple
-- knowledge bases, one knowledge base may be reused by multiple agents in the same organization.
-- The composite primary key is its own uniqueness guarantee; a separate single-column index on
-- agent_id would be redundant (it's already the PK's leftmost column).
CREATE INDEX idx_agent_knowledge_bases_knowledge_base_id ON agent_knowledge_bases (knowledge_base_id);

-- Deliberately separate from llm_usage_records (chat completions) rather than mixed into it --
-- embeddings are a different resource with a different cost/usage shape (many small calls per
-- document upload, one small call per chat query) and are NOT currently gated by
-- organization_llm_quotas, which is scoped to chat completion request/token limits specifically.
-- This table exists for cost visibility/audit only in this phase; the primary embedding-cost
-- control is upload-time duplicate detection (see idx_knowledge_documents_checksum) rather than
-- a quota gate. See KnowledgeDocumentService/RetrievalService and the README's Cost Control
-- section for the full reasoning.
CREATE TABLE knowledge_usage_records (
    id                UUID PRIMARY KEY,
    organization_id   UUID NULL,
    knowledge_base_id UUID NULL,
    document_id       UUID NULL,
    usage_type        VARCHAR(30) NOT NULL,
    provider          VARCHAR(30) NOT NULL,
    model             VARCHAR(100) NOT NULL,
    token_count       INTEGER NOT NULL DEFAULT 0,
    status            VARCHAR(30) NOT NULL,
    created_at        TIMESTAMP NOT NULL,
    CONSTRAINT fk_knowledge_usage_records_organization FOREIGN KEY (organization_id)
        REFERENCES organizations (id) ON DELETE SET NULL,
    CONSTRAINT fk_knowledge_usage_records_knowledge_base FOREIGN KEY (knowledge_base_id)
        REFERENCES knowledge_bases (id) ON DELETE SET NULL,
    CONSTRAINT fk_knowledge_usage_records_document FOREIGN KEY (document_id)
        REFERENCES knowledge_documents (id) ON DELETE SET NULL
);
-- SET NULL (not CASCADE) matches llm_usage_records: usage history is audit-adjacent and must
-- survive deletion of whatever generated it.

CREATE INDEX idx_knowledge_usage_records_organization_id_created_at ON knowledge_usage_records (organization_id, created_at);

-- RBAC: knowledge-base management reuses the existing organization-scoped permission model
-- (OrganizationMembershipService.requirePermission) -- no new authorization mechanism. Two new
-- permission codes, granted to the same system roles as the closest existing analog,
-- AGENT_VIEW/AGENT_MANAGE (V2): OWNER and ADMIN get both: MEMBER gets both (matching MEMBER's
-- existing full agent CRUD); VIEWER gets read-only KNOWLEDGE_VIEW only.
INSERT INTO permissions (id, code, description, created_at, updated_at) VALUES
    (gen_random_uuid(), 'KNOWLEDGE_VIEW',   'View knowledge bases, documents, and their processing status', now(), now()),
    (gen_random_uuid(), 'KNOWLEDGE_MANAGE', 'Create, update, and delete knowledge bases and documents, and attach them to agents', now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name IN ('OWNER', 'ADMIN', 'MEMBER')
  AND p.code IN ('KNOWLEDGE_VIEW', 'KNOWLEDGE_MANAGE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r CROSS JOIN permissions p
WHERE r.organization_id IS NULL
  AND r.name = 'VIEWER'
  AND p.code = 'KNOWLEDGE_VIEW';
