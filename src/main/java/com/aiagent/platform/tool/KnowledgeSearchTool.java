package com.aiagent.platform.tool;

import com.aiagent.platform.knowledge.RetrievalService;
import com.aiagent.platform.knowledge.RetrievedChunkContext;
import com.aiagent.platform.knowledge.RetrievedContext;
import com.aiagent.platform.llm.ToolDefinition;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The first concrete tool: lets the model explicitly search the agent's attached knowledge
 * bases mid-conversation, with a query IT chooses -- reuses {@link RetrievalService} directly
 * (the exact same pgvector-backed, tenant-scoped retrieval {@code ChatService} already calls
 * automatically before every turn); nothing about retrieval itself is duplicated here.
 *
 * <p><strong>Why this doesn't duplicate the existing automatic RAG injection:</strong> {@code
 * ChatService} already runs one automatic retrieval per user turn, using the user's raw message
 * as the query, before the model ever sees it -- a good default, but a single, fixed-query pass.
 * This tool gives the model agency the automatic pass structurally cannot: it can run a
 * *different*, refined, or follow-up query mid-turn (e.g. after asking itself what it actually
 * needs, or decomposing a broad question into a more specific one), and can search again inside
 * the same tool-calling loop if the first search wasn't enough. The two are complementary, not
 * redundant -- automatic RAG is the cheap baseline; this tool is the model-directed escape hatch.
 *
 * <p>Tenant isolation is inherited entirely from {@link RetrievalService}: {@link #execute} uses
 * only {@link ToolExecutionContext#organizationId()}/{@link ToolExecutionContext#agentId()} --
 * the trusted values {@code AgentRuntime} resolved before the model ever ran -- and never reads
 * either from {@code arguments}, which is untrusted model output. The result deliberately omits
 * {@code documentId}/chunk ids (see {@code RetrievedSource}'s own Javadoc for why those are
 * already treated as internal) -- only {@code content}/{@code source}/{@code page} are returned.
 */
@Component
public class KnowledgeSearchTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchTool.class);
    private static final String NAME = "search_knowledge_base";

    private final RetrievalService retrievalService;
    private final ObjectMapper objectMapper;

    public KnowledgeSearchTool(RetrievalService retrievalService, ObjectMapper objectMapper) {
        this.retrievalService = retrievalService;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Search this agent's attached knowledge base for content relevant to a specific query. Use "
                        + "this when you need to look up something that may not already be covered by the "
                        + "context you were given, or when you want to try a more specific or different "
                        + "search than what was automatically provided.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "query", Map.of("type", "string", "description", "The search query to run against the knowledge base.")),
                        "required", List.of("query")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Knowledge Search", ToolCategory.KNOWLEDGE, ToolRiskLevel.READ_ONLY, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String query = arguments.path("query").asString("");
        if (query.isBlank()) {
            return ToolExecutionOutcome.failure("query must not be blank");
        }

        try {
            RetrievedContext retrieved = retrievalService.retrieve(context.organizationId(), context.agentId(), query);
            List<Map<String, Object>> results = retrieved.chunks().stream().map(this::toResultEntry).toList();
            String resultJson = objectMapper.writeValueAsString(Map.of("results", results, "count", results.size()));
            return ToolExecutionOutcome.success(resultJson);
        } catch (RuntimeException ex) {
            log.error(
                    "Knowledge search tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Knowledge search failed");
        }
    }

    private Map<String, Object> toResultEntry(RetrievedChunkContext chunk) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("content", chunk.content());
        entry.put("source", chunk.source().filename());
        if (chunk.source().pageNumber() != null) {
            entry.put("page", chunk.source().pageNumber());
        }
        return entry;
    }
}
