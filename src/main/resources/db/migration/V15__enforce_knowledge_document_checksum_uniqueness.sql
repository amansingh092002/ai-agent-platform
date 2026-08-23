-- KnowledgeDocumentService's upload-time duplicate detection (SELECT by knowledge_base_id +
-- checksum, then insert if absent) is a check-then-act race: two concurrent uploads of
-- byte-identical content to the same knowledge base could both pass the check before either
-- committed, each going on to extract/chunk/embed the same content -- wasted embedding cost for
-- content already present, defeating the whole point of checksum-based duplicate detection under
-- concurrency. A real UNIQUE constraint makes duplicate detection atomic at the database level:
-- the losing concurrent insert now fails immediately with a constraint violation, which
-- KnowledgeDocumentService translates to the existing DuplicateDocumentException (409) instead of
-- a generic error. The application-level SELECT check remains as a fast-path that avoids the
-- (rare) concurrent-duplicate case's wasted file-storage I/O for the common, non-concurrent case.
DROP INDEX idx_knowledge_documents_checksum;

ALTER TABLE knowledge_documents
    ADD CONSTRAINT uq_knowledge_documents_kb_checksum UNIQUE (knowledge_base_id, checksum);
