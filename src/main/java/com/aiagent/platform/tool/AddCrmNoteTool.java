package com.aiagent.platform.tool;

import com.aiagent.platform.crm.CrmSyncResult;
import com.aiagent.platform.crm.CrmSyncService;
import com.aiagent.platform.lead.Lead;
import com.aiagent.platform.lead.LeadRepository;
import com.aiagent.platform.llm.ToolDefinition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Adds a note to the CRM record for the lead captured in the current conversation -- lets the
 * model annotate a customer's CRM record mid-conversation (e.g. "confirmed interest in 3BHK,
 * budget flexible") without needing a separate dashboard action. Deliberately does NOT duplicate
 * {@code LeadService}'s own capture/sync logic (see {@code CrmSyncService}'s Javadoc) -- this tool
 * only resolves which lead the note belongs to and delegates.
 *
 * <p>Scoped to the lead captured in THIS trusted conversation (see {@link
 * ToolExecutionContext#conversationId()}) -- a customer's lead from a different, earlier
 * conversation is not reachable from here (this platform does not track a durable visitor-to-lead
 * mapping across conversations, only {@code Lead.conversationId} of whichever conversation first
 * captured it). If no lead has been captured yet in this conversation, this tool fails safely
 * rather than guessing.
 *
 * <p><strong>Security:</strong> {@code organizationId}/{@code conversationId} always come from the
 * trusted {@link ToolExecutionContext}, never from {@code arguments} -- matching every other tool
 * in this codebase. The model supplies only the note text.
 */
@Component
public class AddCrmNoteTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(AddCrmNoteTool.class);
    private static final String NAME = "add_crm_note";
    private static final int MAX_NOTE_LENGTH = 1000;

    private final LeadRepository leadRepository;
    private final CrmSyncService crmSyncService;
    private final ObjectMapper objectMapper;

    public AddCrmNoteTool(LeadRepository leadRepository, CrmSyncService crmSyncService, ObjectMapper objectMapper) {
        this.leadRepository = leadRepository;
        this.crmSyncService = crmSyncService;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Add a note to this customer's CRM record, e.g. to record a preference, objection, or "
                        + "detail they mentioned. Only useful if a lead has already been captured for this "
                        + "conversation and an external CRM is connected -- if either is not true, this will "
                        + "fail safely and you should continue the conversation normally.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "note", Map.of("type", "string", "description", "The note text to add to the customer's CRM record.")),
                        "required", List.of("note")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Add CRM Note", ToolCategory.CRM, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String note = arguments.path("note").asString(null);
        if (note == null || note.isBlank()) {
            return ToolExecutionOutcome.failure("note must not be blank");
        }
        if (note.length() > MAX_NOTE_LENGTH) {
            return ToolExecutionOutcome.failure("note must be at most " + MAX_NOTE_LENGTH + " characters");
        }

        try {
            Optional<Lead> lead = leadRepository.findTopByOrganizationIdAndConversationIdOrderByCreatedAtDesc(
                    context.organizationId(), context.conversationId());
            if (lead.isEmpty()) {
                return ToolExecutionOutcome.failure("No lead has been captured for this conversation yet");
            }
            if (context.dryRun()) {
                return ToolExecutionOutcome.success(objectMapper.writeValueAsString(Map.of("noteAdded", true, "simulated", true)));
            }

            CrmSyncResult result = crmSyncService.addNote(context.organizationId(), lead.get().getId(), note);
            if (!result.success()) {
                return ToolExecutionOutcome.failure(result.errorMessage());
            }
            return ToolExecutionOutcome.success(objectMapper.writeValueAsString(Map.of("noteAdded", true)));
        } catch (RuntimeException ex) {
            log.error(
                    "Add CRM note tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Adding the CRM note failed");
        }
    }
}
