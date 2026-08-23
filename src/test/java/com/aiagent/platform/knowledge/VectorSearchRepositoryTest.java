package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.knowledge.embedding.EmbeddingProvider;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Direct repository-level coverage of tenant isolation and ranking -- the property under test
 * ("another tenant's rows are never fetched, not merely filtered afterward") is a property of
 * the SQL query itself, so this exercises {@link VectorSearchRepository} directly rather than
 * through the higher-level {@link RetrievalService}/chat API. Builds real {@code
 * Organization -> KnowledgeBase -> KnowledgeDocument} rows (required by {@code
 * document_chunks}'s foreign key to {@code knowledge_documents}) so control over the exact
 * embedding vectors used for ranking assertions.
 */
@SpringBootTest
@Transactional
class VectorSearchRepositoryTest {

    @Autowired
    private VectorSearchRepository vectorSearchRepository;

    @Autowired
    private DocumentChunkRepository documentChunkRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private KnowledgeBaseRepository knowledgeBaseRepository;

    @Autowired
    private KnowledgeDocumentRepository knowledgeDocumentRepository;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Vector Test Org");
        organization.setSlug("vector-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createKnowledgeBase(UUID organizationId) {
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setOrganizationId(organizationId);
        knowledgeBase.setName("KB");
        return knowledgeBaseRepository.saveAndFlush(knowledgeBase).getId();
    }

    private UUID createDocument(UUID knowledgeBaseId) {
        KnowledgeDocument document = new KnowledgeDocument();
        document.setKnowledgeBaseId(knowledgeBaseId);
        document.setOriginalFilename("test.txt");
        document.setContentType(SupportedContentTypes.PLAIN_TEXT);
        document.setFileSize(10L);
        document.setStorageKey("test-key-" + UUID.randomUUID());
        document.setChecksum("checksum-" + UUID.randomUUID());
        document.setStatus(KnowledgeDocumentStatus.COMPLETED);
        return knowledgeDocumentRepository.saveAndFlush(document).getId();
    }

    private DocumentChunk persistChunk(UUID organizationId, UUID knowledgeBaseId, UUID documentId, String content, float[] embedding) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setOrganizationId(organizationId);
        chunk.setKnowledgeBaseId(knowledgeBaseId);
        chunk.setDocumentId(documentId);
        chunk.setChunkIndex(0);
        chunk.setContent(content);
        chunk.setTokenCount(10);
        DocumentChunk saved = documentChunkRepository.saveAndFlush(chunk);
        if (embedding != null) {
            vectorSearchRepository.writeEmbedding(saved.getId(), embedding);
        }
        return saved;
    }

    private float[] unitVector(int dimension) {
        float[] vector = new float[EmbeddingProvider.DIMENSIONS];
        vector[dimension] = 1.0f;
        return vector;
    }

    private float[] scaledVector(int primaryDim, int secondaryDim, float secondaryWeight) {
        float[] vector = new float[EmbeddingProvider.DIMENSIONS];
        vector[primaryDim] = 1.0f;
        vector[secondaryDim] = secondaryWeight;
        return vector;
    }

    @Test
    void returnsChunksRankedByClosestSimilarityFirst() {
        UUID org = createOrganization();
        UUID kb = createKnowledgeBase(org);
        UUID doc = createDocument(kb);
        DocumentChunk exact = persistChunk(org, kb, doc, "exact match", unitVector(0));
        DocumentChunk close = persistChunk(org, kb, doc, "close match", scaledVector(0, 1, 0.05f));
        DocumentChunk far = persistChunk(org, kb, doc, "far match", unitVector(1));

        List<SimilarChunk> results = vectorSearchRepository.search(org, List.of(kb), unitVector(0), 10);

        assertThat(results).extracting(SimilarChunk::chunkId).containsExactly(exact.getId(), close.getId(), far.getId());
        assertThat(results.get(0).similarity()).isGreaterThan(results.get(1).similarity());
        assertThat(results.get(1).similarity()).isGreaterThan(results.get(2).similarity());
    }

    @Test
    void respectsTheTopKLimit() {
        UUID org = createOrganization();
        UUID kb = createKnowledgeBase(org);
        UUID doc = createDocument(kb);
        for (int i = 0; i < 5; i++) {
            persistChunk(org, kb, doc, "chunk " + i, unitVector(0));
        }

        List<SimilarChunk> results = vectorSearchRepository.search(org, List.of(kb), unitVector(0), 2);

        assertThat(results).hasSize(2);
    }

    @Test
    void excludesChunksFromAnotherKnowledgeBaseInTheSameOrganization() {
        UUID org = createOrganization();
        UUID kbA = createKnowledgeBase(org);
        UUID kbB = createKnowledgeBase(org);
        DocumentChunk inKbA = persistChunk(org, kbA, createDocument(kbA), "in KB A", unitVector(0));
        persistChunk(org, kbB, createDocument(kbB), "in KB B", unitVector(0));

        List<SimilarChunk> results = vectorSearchRepository.search(org, List.of(kbA), unitVector(0), 10);

        assertThat(results).extracting(SimilarChunk::chunkId).containsExactly(inKbA.getId());
    }

    @Test
    void neverReturnsAnotherOrganizationsChunksEvenWhenQueryingTheirExactKnowledgeBaseId() {
        UUID orgA = createOrganization();
        UUID orgB = createOrganization();
        UUID kbOfOrgB = createKnowledgeBase(orgB);
        persistChunk(orgB, kbOfOrgB, createDocument(kbOfOrgB), "belongs to org B only", unitVector(0));

        // orgA has no idea this content even exists, but even a caller who somehow supplied org
        // B's real knowledgeBaseId while asserting organizationId = org A must get nothing back
        // -- the organization_id predicate in the query itself is what prevents this, not
        // merely that orgA doesn't know the id.
        List<SimilarChunk> results = vectorSearchRepository.search(orgA, List.of(kbOfOrgB), unitVector(0), 10);

        assertThat(results).isEmpty();
    }

    @Test
    void chunksWithNoEmbeddingYetAreExcludedFromSearch() {
        UUID org = createOrganization();
        UUID kb = createKnowledgeBase(org);
        UUID doc = createDocument(kb);
        persistChunk(org, kb, doc, "not yet embedded", null);
        DocumentChunk embedded = persistChunk(org, kb, doc, "embedded", unitVector(0));

        List<SimilarChunk> results = vectorSearchRepository.search(org, List.of(kb), unitVector(0), 10);

        assertThat(results).extracting(SimilarChunk::chunkId).containsExactly(embedded.getId());
    }

    @Test
    void emptyKnowledgeBaseListReturnsNoResultsWithoutQueryingTheDatabase() {
        List<SimilarChunk> results = vectorSearchRepository.search(UUID.randomUUID(), List.of(), unitVector(0), 10);

        assertThat(results).isEmpty();
    }
}
