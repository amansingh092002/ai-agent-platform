package com.aiagent.platform.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns "everything stored for this customer" into a small, bounded {@link MemoryContext} --
 * {@code AgentRuntime}/{@code ChatService} must never inject the entire memory table into a
 * prompt (see the phase's own explicit requirement). Relevance in V1 is simply recency
 * (most-recently-updated first, via {@link AgentMemoryRepository}'s own ordering) -- deliberately
 * NOT a pgvector semantic search: a customer's durable-fact set is expected to be a handful of
 * short rows (budget, location, property type, ...), not a corpus large enough to need ranking
 * beyond "what did we last hear," so introducing embeddings here would add real cost/complexity
 * for no observable benefit at this scale. If per-customer memory volume ever grows large enough
 * that recency stops being a good enough proxy for relevance, this is the one place to swap in a
 * pgvector-backed search (reusing the same {@code vector} extension/index the Knowledge Base + RAG
 * phase already established) -- not a new vector database.
 *
 * <p>Bounded two ways, both configurable: {@code app.memory.max-memories-per-request} (a hard cap
 * on row count) and {@code app.memory.max-context-characters} (a hard cap on the assembled
 * block's size) -- mirrors {@code RetrievalService}'s {@code maxContextTokens} budget, and always
 * includes at least the single most-recent fact even if it alone is close to the character
 * budget, same "at least one match beats none" reasoning.
 */
@Service
public class MemoryRetrievalService {

    private final AgentMemoryRepository agentMemoryRepository;
    private final int maxMemories;
    private final int maxContextCharacters;

    public MemoryRetrievalService(
            AgentMemoryRepository agentMemoryRepository,
            @Value("${app.memory.max-memories-per-request:10}") int maxMemories,
            @Value("${app.memory.max-context-characters:2000}") int maxContextCharacters) {
        this.agentMemoryRepository = agentMemoryRepository;
        this.maxMemories = maxMemories;
        this.maxContextCharacters = maxContextCharacters;
    }

    @Transactional(readOnly = true)
    public MemoryContext retrieve(UUID agentId, MemorySubjectRef subject) {
        List<AgentMemory> stored = agentMemoryRepository
                .findByAgentIdAndSubjectTypeAndSubjectIdOrderByUpdatedAtDesc(agentId, subject.subjectType(), subject.subjectId());
        if (stored.isEmpty()) {
            return MemoryContext.empty();
        }

        List<AgentMemory> bounded = new ArrayList<>();
        int charsUsed = 0;
        for (AgentMemory memory : stored) {
            if (bounded.size() >= maxMemories) {
                break;
            }
            int cost = memory.getKey().length() + memory.getValue().length() + 4; // "- " + ": " formatting overhead
            if (!bounded.isEmpty() && charsUsed + cost > maxContextCharacters) {
                break;
            }
            bounded.add(memory);
            charsUsed += cost;
        }
        return new MemoryContext(bounded);
    }
}
