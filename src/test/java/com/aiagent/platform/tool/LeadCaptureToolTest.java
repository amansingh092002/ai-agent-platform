package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.lead.LeadStatus;
import com.aiagent.platform.lead.LeadValidationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, {@link LeadService} mocked. Mirrors {@code
 * KnowledgeSearchToolTest}: the security-critical property under test is that {@link
 * ToolExecutionContext}'s organization/agent/conversation ids are the ONLY values ever passed to
 * {@link LeadService#captureLead}, regardless of anything a malicious or confused model puts in
 * its tool call {@code arguments}.
 */
class LeadCaptureToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext trustedContext(UUID organizationId, UUID agentId, UUID conversationId) {
        return new ToolExecutionContext(organizationId, agentId, conversationId, "visitor-1", "req-1");
    }

    /** {@code Lead.id} is {@code @GeneratedValue} with no public setter (correctly -- an id must never be fabricated by application code); {@link ReflectionTestUtils} is the standard way to give a non-persisted test fixture an id as if it had been saved. */
    private Lead fakeLead(UUID organizationId, UUID agentId, UUID conversationId, LeadStatus status) {
        Lead lead = new Lead();
        ReflectionTestUtils.setField(lead, "id", UUID.randomUUID());
        lead.setOrganizationId(organizationId);
        lead.setAgentId(agentId);
        lead.setConversationId(conversationId);
        lead.setName("Jane Doe");
        lead.setStatus(status);
        return lead;
    }

    @Test
    void successfulCaptureReturnsAStructuredResultWithTheLeadIdAndStatus() {
        LeadService leadService = mock(LeadService.class);
        UUID organizationId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        Lead lead = fakeLead(organizationId, agentId, conversationId, LeadStatus.NEW);
        when(leadService.captureLead(eq(organizationId), eq(agentId), eq(conversationId), any(), any(), any(), any(), any(), any()))
                .thenReturn(new LeadCaptureOutcome(lead, true));

        LeadCaptureTool tool = new LeadCaptureTool(leadService, objectMapper);
        var arguments = objectMapper.readTree("{\"name\":\"Jane Doe\",\"email\":\"jane@example.com\",\"requirement\":\"Interested in the pro plan\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, agentId, conversationId));

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"isNewLead\":true").contains("\"status\":\"NEW\"");
    }

    @Test
    void aDryRunContextNeverCallsTheRealLeadServiceAndReturnsASimulatedResult() {
        LeadService leadService = mock(LeadService.class);
        LeadCaptureTool tool = new LeadCaptureTool(leadService, objectMapper);
        var arguments = objectMapper.readTree("{\"name\":\"Jane Doe\",\"email\":\"jane@example.com\"}");
        ToolExecutionContext dryRunContext =
                new ToolExecutionContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "visitor-1", "req-1", true);

        ToolExecutionOutcome outcome = tool.execute(arguments, dryRunContext);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"simulated\":true");
        verify(leadService, never()).captureLead(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void validationFailureFromTheServiceIsRelayedAsASafeFailureOutcome() {
        LeadService leadService = mock(LeadService.class);
        when(leadService.captureLead(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new LeadValidationException("A lead requires an email or a phone number"));

        LeadCaptureTool tool = new LeadCaptureTool(leadService, objectMapper);
        var arguments = objectMapper.readTree("{\"name\":\"Jane Doe\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).isEqualTo("A lead requires an email or a phone number");
    }

    @Test
    void anUnexpectedExceptionFromTheServiceNeverPropagatesAndBecomesASafeFailure() {
        LeadService leadService = mock(LeadService.class);
        when(leadService.captureLead(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("duplicate key value violates unique constraint -- internal detail"));

        LeadCaptureTool tool = new LeadCaptureTool(leadService, objectMapper);
        var arguments = objectMapper.readTree("{\"name\":\"Jane Doe\",\"email\":\"jane@example.com\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).doesNotContain("constraint").doesNotContain("internal detail");
    }

    /** The core security test, matching {@code KnowledgeSearchToolTest}'s equivalent: forged tenant ids inside tool-call arguments must have zero effect. */
    @Test
    void forgedOrganizationAgentAndConversationIdsInsideToolArgumentsAreCompletelyIgnored() {
        LeadService leadService = mock(LeadService.class);
        UUID realOrganizationId = UUID.randomUUID();
        UUID realAgentId = UUID.randomUUID();
        UUID realConversationId = UUID.randomUUID();
        UUID forgedOrganizationId = UUID.randomUUID();
        UUID forgedAgentId = UUID.randomUUID();
        UUID forgedConversationId = UUID.randomUUID();
        Lead lead = fakeLead(realOrganizationId, realAgentId, realConversationId, LeadStatus.NEW);
        when(leadService.captureLead(eq(realOrganizationId), eq(realAgentId), eq(realConversationId), any(), any(), any(), any(), any(), any()))
                .thenReturn(new LeadCaptureOutcome(lead, true));

        LeadCaptureTool tool = new LeadCaptureTool(leadService, objectMapper);
        var maliciousArguments = objectMapper.readTree(
                "{\"name\":\"Jane Doe\",\"email\":\"jane@example.com\",\"organizationId\":\"" + forgedOrganizationId
                        + "\",\"agentId\":\"" + forgedAgentId + "\",\"conversationId\":\"" + forgedConversationId + "\"}");

        tool.execute(maliciousArguments, trustedContext(realOrganizationId, realAgentId, realConversationId));

        verify(leadService).captureLead(eq(realOrganizationId), eq(realAgentId), eq(realConversationId), any(), any(), any(), any(), any(), any());
        verify(leadService, never()).captureLead(eq(forgedOrganizationId), any(), any(), any(), any(), any(), any(), any(), any());
        verify(leadService, never()).captureLead(any(), eq(forgedAgentId), any(), any(), any(), any(), any(), any(), any());
        verify(leadService, never()).captureLead(any(), any(), eq(forgedConversationId), any(), any(), any(), any(), any(), any());
    }
}
