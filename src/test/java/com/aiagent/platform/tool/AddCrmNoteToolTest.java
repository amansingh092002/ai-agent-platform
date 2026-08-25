package com.aiagent.platform.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.crm.CrmSyncResult;
import com.aiagent.platform.crm.CrmSyncService;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plain unit test -- no Spring context, every collaborator mocked. Mirrors {@code
 * LeadCaptureToolTest}: the security-critical property is that {@link
 * ToolExecutionContext#organizationId()}/{@link ToolExecutionContext#conversationId()} are the
 * ONLY values ever used to resolve which lead a note is added to, regardless of anything a model
 * puts in its tool call {@code arguments}.
 */
class AddCrmNoteToolTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private ToolExecutionContext trustedContext(UUID organizationId, UUID conversationId) {
        return new ToolExecutionContext(organizationId, UUID.randomUUID(), conversationId, "visitor-1", "req-1");
    }

    private Lead fakeLead(UUID organizationId, UUID conversationId) {
        Lead lead = new Lead();
        ReflectionTestUtils.setField(lead, "id", UUID.randomUUID());
        lead.setOrganizationId(organizationId);
        lead.setConversationId(conversationId);
        lead.setName("Jane Doe");
        return lead;
    }

    @Test
    void addingANoteToAnAlreadySyncedLeadSucceeds() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        UUID organizationId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        Lead lead = fakeLead(organizationId, conversationId);
        when(leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(organizationId, conversationId))
                .thenReturn(Optional.of(lead));
        when(crmSyncService.addNote(eq(organizationId), eq(lead.getId()), eq("Interested in a demo")))
                .thenReturn(CrmSyncResult.success("contact_1"));

        AddCrmNoteTool tool = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper);
        var arguments = objectMapper.readTree("{\"note\":\"Interested in a demo\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, conversationId));

        assertThat(outcome.success()).isTrue();
    }

    @Test
    void aDryRunContextNeverCallsTheRealCrmSyncServiceAndReturnsASimulatedResult() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        UUID organizationId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        Lead lead = fakeLead(organizationId, conversationId);
        when(leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(organizationId, conversationId))
                .thenReturn(Optional.of(lead));
        AddCrmNoteTool tool = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper);
        var arguments = objectMapper.readTree("{\"note\":\"Interested in a demo\"}");
        ToolExecutionContext dryRunContext =
                new ToolExecutionContext(organizationId, UUID.randomUUID(), conversationId, "visitor-1", "req-1", true);

        ToolExecutionOutcome outcome = tool.execute(arguments, dryRunContext);

        assertThat(outcome.success()).isTrue();
        assertThat(outcome.resultJson()).contains("\"simulated\":true");
        verify(crmSyncService, never()).addNote(any(), any(), any());
    }

    @Test
    void noLeadCapturedYetInThisConversationFailsSafely() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        UUID organizationId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        when(leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(organizationId, conversationId))
                .thenReturn(Optional.empty());

        AddCrmNoteTool tool = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper);
        var arguments = objectMapper.readTree("{\"note\":\"Interested in a demo\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, conversationId));

        assertThat(outcome.success()).isFalse();
        verify(crmSyncService, never()).addNote(any(), any(), any());
    }

    @Test
    void aBlankNoteIsRejected() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        var arguments = objectMapper.readTree("{\"note\":\"  \"}");

        ToolExecutionOutcome outcome = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper)
                .execute(arguments, trustedContext(UUID.randomUUID(), UUID.randomUUID()));

        assertThat(outcome.success()).isFalse();
        verify(leadRepository, never()).findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(any(), any());
    }

    @Test
    void aCrmSyncFailureIsRelayedAsASafeFailure() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        UUID organizationId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        Lead lead = fakeLead(organizationId, conversationId);
        when(leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(organizationId, conversationId))
                .thenReturn(Optional.of(lead));
        when(crmSyncService.addNote(any(), any(), any())).thenReturn(CrmSyncResult.failure("No CRM is currently connected for this organization."));

        AddCrmNoteTool tool = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper);
        var arguments = objectMapper.readTree("{\"note\":\"Interested in a demo\"}");

        ToolExecutionOutcome outcome = tool.execute(arguments, trustedContext(organizationId, conversationId));

        assertThat(outcome.success()).isFalse();
        assertThat(outcome.errorMessage()).isEqualTo("No CRM is currently connected for this organization.");
    }

    /** The core security test, matching {@code LeadCaptureToolTest}'s equivalent: a forged organizationId/conversationId inside tool-call arguments must have zero effect. */
    @Test
    void forgedOrganizationAndConversationIdsInsideToolArgumentsAreCompletelyIgnored() {
        LeadRepository leadRepository = mock(LeadRepository.class);
        CrmSyncService crmSyncService = mock(CrmSyncService.class);
        UUID realOrganizationId = UUID.randomUUID();
        UUID realConversationId = UUID.randomUUID();
        UUID forgedOrganizationId = UUID.randomUUID();
        UUID forgedConversationId = UUID.randomUUID();
        Lead lead = fakeLead(realOrganizationId, realConversationId);
        when(leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(realOrganizationId, realConversationId))
                .thenReturn(Optional.of(lead));
        when(crmSyncService.addNote(eq(realOrganizationId), eq(lead.getId()), any())).thenReturn(CrmSyncResult.success("contact_1"));

        AddCrmNoteTool tool = new AddCrmNoteTool(leadRepository, crmSyncService, objectMapper);
        var maliciousArguments = objectMapper.readTree(
                "{\"note\":\"note text\",\"organizationId\":\"" + forgedOrganizationId + "\",\"conversationId\":\"" + forgedConversationId + "\"}");

        tool.execute(maliciousArguments, trustedContext(realOrganizationId, realConversationId));

        verify(leadRepository).findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(realOrganizationId, realConversationId);
        verify(leadRepository, never()).findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(eq(forgedOrganizationId), any());
        verify(leadRepository, never()).findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(any(), eq(forgedConversationId));
        verify(crmSyncService, never()).addNote(eq(forgedOrganizationId), any(), any());
    }
}
