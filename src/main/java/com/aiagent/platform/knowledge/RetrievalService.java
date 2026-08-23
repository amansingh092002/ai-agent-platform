package com.aiagent.platform.knowledge;

import com.aiagent.platform.knowledge.embedding.EmbeddingProvider;
import com.aiagent.platform.knowledge.embedding.EmbeddingResult;
import com.aiagent.platform.llm.UsageRequestStatus;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns one chat query into ranked, tenant-scoped, grounded context. Pipeline: resolve the
 * agent's knowledge bases -> if none, return {@link RetrievedContext#empty()} immediately
 * (preserves existing no-knowledge-base chat behavior exactly, see {@code ChatService}) ->
 * embed the query -> tenant-scoped vector search (see {@link VectorSearchRepository#search},
 * which puts {@code organizationId}/{@code knowledgeBaseId} filtering directly into the
 * similarity-search query itself) -> apply the configured similarity threshold -> greedily pack
 * results into the configured max context token budget, always including at least one match
 * above threshold if one exists.
 *
 * <p>{@code topK}, {@code similarityThreshold}, and {@code maxContextTokens} are all
 * configurable (and therefore profile-aware) via {@code app.knowledge.retrieval.*} -- see
 * application.yaml. Retrieved text is NEVER sent to the LLM unbounded: {@code maxContextTokens}
 * is a hard cap on how much of it {@link RetrievedContext#toPromptBlock()} can ever produce.
 */
@Service
public class RetrievalService {

    private final AgentKnowledgeBaseRepository agentKnowledgeBaseRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final VectorSearchRepository vectorSearchRepository;
    private final KnowledgeUsageRecordRepository knowledgeUsageRecordRepository;
    private final EmbeddingProvider embeddingProvider;
    private final int topK;
    private final double similarityThreshold;
    private final int maxContextTokens;

    public RetrievalService(
            AgentKnowledgeBaseRepository agentKnowledgeBaseRepository,
            KnowledgeDocumentRepository knowledgeDocumentRepository,
            VectorSearchRepository vectorSearchRepository,
            KnowledgeUsageRecordRepository knowledgeUsageRecordRepository,
            EmbeddingProvider embeddingProvider,
            @Value("${app.knowledge.retrieval.top-k:5}") int topK,
            @Value("${app.knowledge.retrieval.similarity-threshold:0.5}") double similarityThreshold,
            @Value("${app.knowledge.retrieval.max-context-tokens:2000}") int maxContextTokens) {
        this.agentKnowledgeBaseRepository = agentKnowledgeBaseRepository;
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.vectorSearchRepository = vectorSearchRepository;
        this.knowledgeUsageRecordRepository = knowledgeUsageRecordRepository;
        this.embeddingProvider = embeddingProvider;
        this.topK = topK;
        this.similarityThreshold = similarityThreshold;
        this.maxContextTokens = maxContextTokens;
    }

    /**
     * Deliberately NOT wrapped in a single {@code @Transactional} spanning the embedding call --
     * only the two DB-only steps (resolving knowledge base ids, recording usage) are
     * transactional; the query embedding call itself (a network round-trip for {@code
     * OpenAiEmbeddingProvider}) runs with no transaction held, matching {@code LlmUsageGuard}'s
     * established pattern.
     */
    public RetrievedContext retrieve(UUID organizationId, UUID agentId, String query) {
        List<UUID> knowledgeBaseIds = resolveKnowledgeBaseIds(agentId);
        if (knowledgeBaseIds.isEmpty()) {
            return RetrievedContext.empty();
        }

        EmbeddingResult queryEmbedding;
        try {
            queryEmbedding = embeddingProvider.generateEmbedding(query);
        } catch (RuntimeException ex) {
            recordUsage(organizationId, 0, UsageRequestStatus.FAILURE);
            throw ex;
        }
        recordUsage(organizationId, queryEmbedding.tokenCount(), UsageRequestStatus.SUCCESS);

        List<SimilarChunk> matches = vectorSearchRepository.search(organizationId, knowledgeBaseIds, queryEmbedding.vector(), topK);
        System.out.println("DEBUG retrieve org=" + organizationId + " kbIds=" + knowledgeBaseIds + " query=" + query + " threshold=" + similarityThreshold + " matches=" + matches.size());
        matches.forEach(m -> System.out.println("DEBUG match sim=" + m.similarity() + " content=" + m.content()));
        List<SimilarChunk> aboveThreshold = matches.stream().filter(m -> m.similarity() >= similarityThreshold).toList();
        if (aboveThreshold.isEmpty()) {
            return RetrievedContext.empty();
        }

        return new RetrievedContext(withinTokenBudget(aboveThreshold));
    }

    @Transactional(readOnly = true)
    List<UUID> resolveKnowledgeBaseIds(UUID agentId) {
        return agentKnowledgeBaseRepository.findByAgentId(agentId).stream().map(AgentKnowledgeBase::getKnowledgeBaseId).toList();
    }

    /** Greedy pack in ranked order, always including at least the single best match even if it alone is close to the budget -- a chat response grounded in one over-budget-ish source beats one grounded in nothing. */
    private List<RetrievedChunkContext> withinTokenBudget(List<SimilarChunk> rankedMatches) {
        Map<UUID, String> filenamesByDocumentId = loadFilenames(rankedMatches);
        List<RetrievedChunkContext> result = new ArrayList<>();
        int tokensUsed = 0;

        for (SimilarChunk chunk : rankedMatches) {
            int chunkTokens = estimateTokens(chunk.content());
            if (!result.isEmpty() && tokensUsed + chunkTokens > maxContextTokens) {
                break;
            }
            String filename = filenamesByDocumentId.getOrDefault(chunk.documentId(), "document");
            result.add(new RetrievedChunkContext(
                    chunk.content(), new RetrievedSource(chunk.documentId(), filename, chunk.pageNumber())));
            tokensUsed += chunkTokens;
        }
        return result;
    }

    private Map<UUID, String> loadFilenames(List<SimilarChunk> matches) {
        List<UUID> documentIds = matches.stream().map(SimilarChunk::documentId).distinct().toList();
        Map<UUID, String> filenames = new HashMap<>();
        knowledgeDocumentRepository.findAllById(documentIds)
                .forEach(document -> filenames.put(document.getId(), document.getOriginalFilename()));
        return filenames;
    }

    @Transactional
    void recordUsage(UUID organizationId, int tokenCount, UsageRequestStatus status) {
        KnowledgeUsageRecord record = new KnowledgeUsageRecord();
        record.setOrganizationId(organizationId);
        record.setUsageType(KnowledgeUsageType.QUERY_EMBEDDING);
        record.setProvider(embeddingProvider.getProviderType());
        record.setModel(embeddingProvider.getModel());
        record.setTokenCount(tokenCount);
        record.setStatus(status);
        knowledgeUsageRecordRepository.save(record);
    }

    /** Same ~4-characters-per-token approximation as {@code TextChunker}/embedding providers -- no real tokenizer dependency exists in this codebase. */
    private int estimateTokens(String text) {
        return Math.max(1, text.length() / 4);
    }
}
