package com.aiagent.platform.knowledge;

import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.common.web.CorrelationIdFilter;
import com.aiagent.platform.knowledge.dto.KnowledgeDocumentResponse;
import com.aiagent.platform.knowledge.embedding.EmbeddingProvider;
import com.aiagent.platform.knowledge.embedding.EmbeddingProviderException;
import com.aiagent.platform.knowledge.embedding.EmbeddingResult;
import com.aiagent.platform.knowledge.extraction.DocumentExtractionException;
import com.aiagent.platform.knowledge.extraction.DocumentTextExtractor;
import com.aiagent.platform.knowledge.extraction.ExtractedText;
import com.aiagent.platform.knowledge.storage.DocumentStorage;
import com.aiagent.platform.llm.UsageRequestStatus;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * Owns the document ingestion pipeline: validate upload -> persist metadata -> store file ->
 * extract text -> normalize -> chunk -> embed -> persist chunks+embeddings -> mark {@code
 * COMPLETED} (or {@code FAILED} with a safe message on any failure). Processes synchronously
 * within the upload request in this phase -- see the class-level tradeoff note below -- using
 * short, separate transactions for each step, mirroring {@code LlmUsageGuard}'s established
 * "no slow I/O (file reads, embedding calls) inside a held transaction" pattern.
 *
 * <p><strong>Synchronous vs. asynchronous processing:</strong> this phase processes documents
 * synchronously (the upload HTTP request does not return until processing finishes) rather than
 * dispatching to a background executor. Tradeoff: upload latency scales with document size/chunk
 * count (each chunk needs an embedding call), which is acceptable for this phase's deliberately
 * small supported formats and is dramatically simpler to reason about and test than asynchronous
 * processing would be -- no polling, no "did the transaction that created this row actually
 * commit before the background job started" race, and every existing test in this codebase
 * already relies on synchronous, single-threaded MockMvc assertions. A future phase can move
 * this to a simple {@code @Async} background executor (explicitly sanctioned as an acceptable
 * evolution) without changing this pipeline's actual steps.
 */
@Service
public class KnowledgeDocumentService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeDocumentService.class);
    private static final String PERMISSION_KNOWLEDGE_MANAGE = "KNOWLEDGE_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final DocumentChunkRepository documentChunkRepository;
    private final VectorSearchRepository vectorSearchRepository;
    private final KnowledgeUsageRecordRepository knowledgeUsageRecordRepository;
    private final DocumentStorage documentStorage;
    private final List<DocumentTextExtractor> extractors;
    private final TextChunker textChunker;
    private final EmbeddingProvider embeddingProvider;
    private final TransactionTemplate transactionTemplate;
    private final long maxFileSizeBytes;
    private final PlanLimitService planLimitService;

    public KnowledgeDocumentService(
            OrganizationMembershipService organizationMembershipService,
            KnowledgeBaseRepository knowledgeBaseRepository,
            KnowledgeDocumentRepository knowledgeDocumentRepository,
            DocumentChunkRepository documentChunkRepository,
            VectorSearchRepository vectorSearchRepository,
            KnowledgeUsageRecordRepository knowledgeUsageRecordRepository,
            DocumentStorage documentStorage,
            List<DocumentTextExtractor> extractors,
            TextChunker textChunker,
            EmbeddingProvider embeddingProvider,
            PlatformTransactionManager transactionManager,
            @Value("${app.knowledge.upload.max-file-size-bytes:10485760}") long maxFileSizeBytes,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.documentChunkRepository = documentChunkRepository;
        this.vectorSearchRepository = vectorSearchRepository;
        this.knowledgeUsageRecordRepository = knowledgeUsageRecordRepository;
        this.documentStorage = documentStorage;
        this.extractors = extractors;
        this.textChunker = textChunker;
        this.embeddingProvider = embeddingProvider;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxFileSizeBytes = maxFileSizeBytes;
        this.planLimitService = planLimitService;
    }

    public KnowledgeDocumentResponse uploadDocument(
            UUID organizationId, UUID knowledgeBaseId, Long userId, MultipartFile file) {
        // One short transaction for the whole authorization-and-lookup prelude: membership.
        // getOrganization() is a lazy association (open-in-view is disabled -- see application.
        // yaml), so it must be touched inside the same transaction that loaded membership, not
        // after it -- this method itself deliberately has no wrapping @Transactional (see the
        // class Javadoc's "no slow I/O inside a held transaction" rule), so without this the
        // membership returned by getActiveMembership's own already-closed transaction would be a
        // dead proxy by the time requireActiveOrganization touches it.
        KnowledgeBase knowledgeBase = transactionTemplate.execute(status -> {
            OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
            organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
            organizationMembershipService.requireActiveOrganization(membership.getOrganization());
            planLimitService.requireDocumentUploadAllowed(organizationId);
            return requireKnowledgeBase(organizationId, knowledgeBaseId);
        });

        validateUpload(file);
        byte[] bytes = readBytes(file);
        String checksum = sha256Hex(bytes);

        if (knowledgeDocumentRepository.findByKnowledgeBaseIdAndChecksum(knowledgeBaseId, checksum).isPresent()) {
            throw new DuplicateDocumentException();
        }

        // The check above is a fast path, not the source of truth: two concurrent uploads of
        // identical content could both pass it before either commits. uq_knowledge_documents_kb_
        // checksum (see V15) is the real, race-free guard -- the loser's insert fails here and is
        // translated to the same DuplicateDocumentException the fast path throws.
        KnowledgeDocument document;
        try {
            document = transactionTemplate.execute(status -> persistAndStore(knowledgeBase, file, bytes, checksum));
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateDocumentException();
        }

        processDocument(document.getId(), organizationId, bytes);

        return toResponse(knowledgeDocumentRepository.findById(document.getId()).orElseThrow(KnowledgeDocumentNotFoundException::new));
    }

    /** Reads require only active membership, matching {@code AgentService}/{@code KnowledgeBaseService}'s established convention -- no explicit permission check on reads, only on writes. */
    @Transactional(readOnly = true)
    public List<KnowledgeDocumentResponse> listDocuments(UUID organizationId, UUID knowledgeBaseId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireKnowledgeBase(organizationId, knowledgeBaseId);
        return knowledgeDocumentRepository.findByKnowledgeBaseIdOrderByCreatedAtDesc(knowledgeBaseId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public KnowledgeDocumentResponse getDocument(UUID organizationId, UUID knowledgeBaseId, UUID documentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        requireKnowledgeBase(organizationId, knowledgeBaseId);
        return toResponse(requireDocument(knowledgeBaseId, documentId));
    }

    @Transactional
    public void deleteDocument(UUID organizationId, UUID knowledgeBaseId, UUID documentId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        requireKnowledgeBase(organizationId, knowledgeBaseId);

        KnowledgeDocument document = requireDocument(knowledgeBaseId, documentId);
        documentStorage.delete(document.getStorageKey());
        knowledgeDocumentRepository.delete(document);
    }

    private void validateUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new UnsupportedDocumentTypeException();
        }
        if (file.getSize() > maxFileSizeBytes) {
            throw new DocumentTooLargeException(maxFileSizeBytes);
        }
        String contentType = file.getContentType();
        if (contentType == null || !SupportedContentTypes.ALL.contains(contentType)) {
            throw new UnsupportedDocumentTypeException();
        }
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new UnsupportedDocumentTypeException();
        }
    }

    private KnowledgeDocument persistAndStore(KnowledgeBase knowledgeBase, MultipartFile file, byte[] bytes, String checksum) {
        KnowledgeDocument document = new KnowledgeDocument();
        document.setKnowledgeBaseId(knowledgeBase.getId());
        document.setOriginalFilename(sanitizeDisplayFilename(file.getOriginalFilename()));
        document.setContentType(file.getContentType());
        document.setFileSize((long) bytes.length);
        document.setChecksum(checksum);
        document.setStatus(KnowledgeDocumentStatus.PENDING);
        document.setChunkCount(0);
        // storage_key is NOT NULL -- set to a placeholder first so the row can be saved to get
        // a generated id, then immediately overwritten with the real key derived from that id.
        document.setStorageKey("pending");
        // Flushed immediately, not just saved: uq_knowledge_documents_kb_checksum (see V15) must
        // be checked NOW, before any file storage I/O below -- otherwise the losing side of a
        // concurrent-duplicate-upload race would write its file to disk before the constraint
        // violation surfaces at commit, leaking an orphaned file no DB row ever references.
        KnowledgeDocument saved = knowledgeDocumentRepository.saveAndFlush(document);

        try {
            String storageKey = documentStorage.store(knowledgeBase.getId(), saved.getId(), new ByteArrayInputStream(bytes));
            saved.setStorageKey(storageKey);
            return knowledgeDocumentRepository.save(saved);
        } catch (IOException ex) {
            throw new DocumentProcessingException("Unable to store the uploaded file", ex);
        }
    }

    /**
     * Runs entirely outside any held transaction (extraction/chunking are CPU-bound but can be
     * slow for a large PDF; embedding generation is a network call for {@code
     * OpenAiEmbeddingProvider}) -- each persistence step below opens its own short transaction.
     */
    private void processDocument(UUID documentId, UUID organizationId, byte[] bytes) {
        transactionTemplate.executeWithoutResult(status -> setStatus(documentId, KnowledgeDocumentStatus.PROCESSING, null));

        try {
            DocumentTextExtractor extractor = resolveExtractor(documentId);
            ExtractedText extractedText = extractor.extract(new ByteArrayInputStream(bytes));
            List<ChunkResult> chunkResults = textChunker.chunk(extractedText);
            if (chunkResults.isEmpty()) {
                throw new DocumentProcessingException("No extractable text was found in this document");
            }

            List<String> texts = chunkResults.stream().map(ChunkResult::content).toList();
            List<EmbeddingResult> embeddings = embeddingProvider.generateEmbeddings(texts);
            if (embeddings.size() != chunkResults.size()) {
                throw new DocumentProcessingException("Embedding generation returned an unexpected number of results");
            }

            transactionTemplate.executeWithoutResult(status -> {
                KnowledgeDocument document = knowledgeDocumentRepository.findById(documentId)
                        .orElseThrow(KnowledgeDocumentNotFoundException::new);
                for (int i = 0; i < chunkResults.size(); i++) {
                    persistChunk(document, organizationId, chunkResults.get(i), embeddings.get(i));
                }
                document.setChunkCount(chunkResults.size());
                document.setStatus(KnowledgeDocumentStatus.COMPLETED);
                document.setProcessingError(null);
                knowledgeDocumentRepository.save(document);
            });

            int totalTokens = embeddings.stream().mapToInt(EmbeddingResult::tokenCount).sum();
            recordUsage(organizationId, documentId, totalTokens, UsageRequestStatus.SUCCESS);
        } catch (Exception ex) {
            log.error(
                    "Document processing failed documentId={} organizationId={} requestId={}",
                    documentId,
                    organizationId,
                    MDC.get(CorrelationIdFilter.MDC_KEY),
                    ex);
            transactionTemplate.executeWithoutResult(
                    status -> setStatus(documentId, KnowledgeDocumentStatus.FAILED, safeErrorMessage(ex)));
            recordUsage(organizationId, documentId, 0, UsageRequestStatus.FAILURE);
        }
    }

    private void persistChunk(KnowledgeDocument document, UUID organizationId, ChunkResult chunkResult, EmbeddingResult embedding) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setDocumentId(document.getId());
        chunk.setKnowledgeBaseId(document.getKnowledgeBaseId());
        chunk.setOrganizationId(organizationId);
        chunk.setChunkIndex(chunkResult.chunkIndex());
        chunk.setContent(chunkResult.content());
        chunk.setTokenCount(chunkResult.estimatedTokenCount());
        chunk.setPageNumber(chunkResult.pageNumber());
        // saveAndFlush, not save: the embedding write immediately below goes through raw JDBC
        // (VectorSearchRepository), bypassing Hibernate's persistence context entirely, so the
        // row must actually exist in Postgres first -- an unflushed save() here would let the
        // embedding UPDATE silently match zero rows.
        DocumentChunk saved = documentChunkRepository.saveAndFlush(chunk);
        vectorSearchRepository.writeEmbedding(saved.getId(), embedding.vector());
    }

    private void setStatus(UUID documentId, KnowledgeDocumentStatus status, String processingError) {
        KnowledgeDocument document =
                knowledgeDocumentRepository.findById(documentId).orElseThrow(KnowledgeDocumentNotFoundException::new);
        document.setStatus(status);
        document.setProcessingError(processingError);
        knowledgeDocumentRepository.save(document);
    }

    private void recordUsage(UUID organizationId, UUID documentId, int totalTokens, UsageRequestStatus status) {
        transactionTemplate.executeWithoutResult(txStatus -> {
            KnowledgeUsageRecord record = new KnowledgeUsageRecord();
            record.setOrganizationId(organizationId);
            record.setDocumentId(documentId);
            record.setUsageType(KnowledgeUsageType.DOCUMENT_EMBEDDING);
            record.setProvider(embeddingProvider.getProviderType());
            record.setModel(embeddingProvider.getModel());
            record.setTokenCount(totalTokens);
            record.setStatus(status);
            knowledgeUsageRecordRepository.save(record);
        });
    }

    private DocumentTextExtractor resolveExtractor(UUID documentId) {
        KnowledgeDocument document =
                knowledgeDocumentRepository.findById(documentId).orElseThrow(KnowledgeDocumentNotFoundException::new);
        return extractors.stream()
                .filter(e -> e.supports(document.getContentType()))
                .findFirst()
                .orElseThrow(UnsupportedDocumentTypeException::new);
    }

    /** Never the raw exception message for anything unexpected -- only known, already-safe messages from this pipeline's own exception types pass through verbatim. */
    private String safeErrorMessage(Exception ex) {
        String message;
        if (ex instanceof DocumentExtractionException
                || ex instanceof DocumentProcessingException
                || ex instanceof EmbeddingProviderException
                || ex instanceof UnsupportedDocumentTypeException) {
            message = ex.getMessage();
        } else {
            message = "Document processing failed due to an unexpected error";
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    /** Display-only sanitization (control characters, length) -- never used to build any filesystem path; see {@code LocalDocumentStorage}. */
    private String sanitizeDisplayFilename(String rawFilename) {
        String name = rawFilename == null ? "document" : rawFilename.replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            name = "document";
        }
        return name.length() > 255 ? name.substring(0, 255) : name;
    }

    private KnowledgeBase requireKnowledgeBase(UUID organizationId, UUID knowledgeBaseId) {
        return knowledgeBaseRepository.findByIdAndOrganizationId(knowledgeBaseId, organizationId)
                .orElseThrow(KnowledgeBaseNotFoundException::new);
    }

    private KnowledgeDocument requireDocument(UUID knowledgeBaseId, UUID documentId) {
        return knowledgeDocumentRepository.findByIdAndKnowledgeBaseId(documentId, knowledgeBaseId)
                .orElseThrow(KnowledgeDocumentNotFoundException::new);
    }

    private String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available on this JVM", ex);
        }
    }

    private KnowledgeDocumentResponse toResponse(KnowledgeDocument document) {
        return new KnowledgeDocumentResponse(
                document.getId(),
                document.getKnowledgeBaseId(),
                document.getOriginalFilename(),
                document.getContentType(),
                document.getFileSize(),
                document.getStatus().name(),
                document.getProcessingError(),
                document.getChunkCount(),
                document.getCreatedAt(),
                document.getUpdatedAt());
    }
}
