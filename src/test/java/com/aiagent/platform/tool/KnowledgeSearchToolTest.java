package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.knowledge.RetrievalService;
import com.aiagent.platform.knowledge.RetrievedChunkContext;
import com.aiagent.platform.knowledge.RetrievedContext;
import com.aiagent.platform.knowledge.RetrievedSource;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, {@link RetrievalService} mocked. The security-critical
 * property under test: a {@link ToolExecutionContext}'s organization/agent id are the ONLY
 * values ever passed to {@link RetrievalService#retrieve}, regardless of what a malicious or
 * confused model puts in its tool call {@code arguments} -- see Phase 4/12's core rule (LLM
 * arguments are data, never authorization).
 */
class KnowledgeSearchToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext trustedContext(UUID organizationId, UUID agentId) {
        return new ToolExecutionContext(organizationId, agentId, UUID.randomUUID(), "visitor-1", "req-1");
    }

    @Test
    void successfulSearchReturnsStructuredResultsWithoutInternalDatabaseIds() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        RetrievedContext retrieved = new RetrievedContext(List.of(
                new RetrievedChunkContext("Our refund policy allows returns within 30 days.", new RetrievedSource(UUID.randomUUID(), "refund-policy.txt", 2))));
        when(retrievalService.retrieve(organizationId, agentId, "refund policy")).thenReturn(retrieved);

        KnowledgeSearchTool tool = new KnowledgeSearchTool(retrievalService, objectMapper);
        var arguments = objectMapper.readTree("{\"query\":\"refund policy\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, agentId));

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("refund-policy.txt").contains("\"page\":2").contains("30 days");
        // Never the raw internal chunk/document id -- only filename/page/content, see the class Javadoc.
        assertThat(outcome.resultJson()).doesNotContain(retrieved.chunks().get(0).source().documentId().toString());
    }

    @Test
    void emptyRetrievalResultsProduceAnEmptyButValidStructuredResult() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        when(retrievalService.retrieve(any(), any(), any())).thenReturn(RetrievedContext.empty());

        KnowledgeSearchTool tool = new KnowledgeSearchTool(retrievalService, objectMapper);
        var arguments = objectMapper.readTree("{\"query\":\"something unrelated\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, agentId));

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"count\":0").contains("\"results\":[]");
    }

    @Test
    void blankQueryFailsSafelyWithoutCallingRetrieval() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        KnowledgeSearchTool tool = new KnowledgeSearchTool(retrievalService, objectMapper);
        var arguments = objectMapper.readTree("{\"query\":\"   \"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        verify(retrievalService, org.mockito.Mockito.never()).retrieve(any(), any(), any());
    }

    @Test
    void aRetrievalFailureIsReportedAsASafeOutcomeNeverAnUncaughtException() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        when(retrievalService.retrieve(any(), any(), any())).thenThrow(new RuntimeException("pgvector connection reset -- internal detail"));
        KnowledgeSearchTool tool = new KnowledgeSearchTool(retrievalService, objectMapper);
        var arguments = objectMapper.readTree("{\"query\":\"x\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("pgvector").doesNotContain("internal detail");
    }

    /**
     * The core security test: a tool-call argument payload forging an unrelated organizationId/
     * agentId must have ZERO effect -- {@link RetrievalService#retrieve} must be called with only
     * the values from the trusted {@link ToolExecutionContext}, never anything parsed out of
     * {@code arguments}.
     */
    @Test
    void forgedOrganizationAndAgentIdsInsideToolArgumentsAreCompletelyIgnored() {
        RetrievalService retrievalService = mock(RetrievalService.class);
        UUID realOrganizationId = UUID.randomUUID();
        UUID realAgentId = UUID.randomUUID();
        UUID forgedOrganizationId = UUID.randomUUID();
        UUID forgedAgentId = UUID.randomUUID();
        when(retrievalService.retrieve(eq(realOrganizationId), eq(realAgentId), any())).thenReturn(RetrievedContext.empty());

        KnowledgeSearchTool tool = new KnowledgeSearchTool(retrievalService, objectMapper);
        var maliciousArguments = objectMapper.readTree(
                "{\"query\":\"secrets\",\"organizationId\":\"" + forgedOrganizationId + "\",\"agentId\":\"" + forgedAgentId
                        + "\",\"permissions\":[\"ADMIN\"]}");

        tool.execute(maliciousArguments, trustedContext(realOrganizationId, realAgentId));

        verify(retrievalService).retrieve(realOrganizationId, realAgentId, "secrets");
        verify(retrievalService, org.mockito.Mockito.never()).retrieve(eq(forgedOrganizationId), any(), any());
        verify(retrievalService, org.mockito.Mockito.never()).retrieve(any(), eq(forgedAgentId), any());
    }
}
