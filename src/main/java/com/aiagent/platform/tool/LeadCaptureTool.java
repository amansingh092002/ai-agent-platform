package com.aiagent.platform.tool;

import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.lead.LeadValidationException;
import com.aiagent.platform.llm.ToolDefinition;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lets a sales/support agent capture a qualified lead mid-conversation. Reuses {@link
 * LeadService} for validation, tenant scoping, and duplicate handling -- this class is a thin
 * adapter between the tool-calling wire format and that domain service, exactly like {@link
 * KnowledgeSearchTool} is a thin adapter over {@code RetrievalService}. The {@code Lead} domain
 * itself has no dependency on this class or on anything tool-calling-related, so it stays usable
 * from a future non-tool entry point (e.g. a manual "add lead" API) without change.
 *
 * <p><strong>Security:</strong> {@link #execute} passes only {@link
 * ToolExecutionContext#organizationId()}/{@link ToolExecutionContext#agentId()}/{@link
 * ToolExecutionContext#conversationId()} -- the trusted values {@code AgentRuntime} resolved
 * before the model ever ran -- to {@link LeadService#captureLead}. Nothing from {@code
 * arguments} is ever used to determine which organization/agent/conversation a lead belongs to,
 * matching every other tool in this codebase.
 */
@Component
public class LeadCaptureTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(LeadCaptureTool.class);
    private static final String NAME = "capture_lead";

    private final LeadService leadService;
    private final ObjectMapper objectMapper;

    public LeadCaptureTool(LeadService leadService, ObjectMapper objectMapper) {
        this.leadService = leadService;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Capture a qualified sales lead from the current conversation. Use this once you have "
                        + "gathered a visitor's name and at least one way to contact them (email or phone), "
                        + "along with what they're interested in. Do not invent contact details the visitor "
                        + "did not actually provide.",
                Map.of(
                        "type", "object",
                        "properties", Map.ofEntries(
                                Map.entry("name", Map.of("type", "string", "description", "The lead's full name.")),
                                Map.entry("email", Map.of("type", "string", "description", "The lead's email address, if provided.")),
                                Map.entry("phone", Map.of("type", "string", "description", "The lead's phone number, if provided.")),
                                Map.entry("company", Map.of("type", "string", "description", "The lead's company name, if mentioned.")),
                                Map.entry(
                                        "requirement",
                                        Map.of("type", "string", "description", "A short summary of what the lead is interested in or needs.")),
                                Map.entry(
                                        "source",
                                        Map.of("type", "string", "description", "A short description of how this lead engaged, e.g. \"website chat\"."))),
                        "required", List.of("name")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Lead Capture", ToolCategory.LEAD_MANAGEMENT, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String name = arguments.path("name").asString(null);
        String email = arguments.path("email").asString(null);
        String phone = arguments.path("phone").asString(null);
        String company = arguments.path("company").asString(null);
        String requirement = arguments.path("requirement").asString(null);
        String source = arguments.path("source").asString(null);

        if (context.dryRun()) {
            String simulatedJson = objectMapper.writeValueAsString(Map.of(
                    "leadId", "00000000-0000-0000-0000-000000000000", "status", "NEW", "isNewLead", true, "simulated", true));
            return ToolExecutionOutcome.success(simulatedJson);
        }

        try {
            LeadCaptureOutcome outcome = leadService.captureLead(
                    context.organizationId(), context.agentId(), context.conversationId(), name, email, phone, company, requirement, source);
            String resultJson = objectMapper.writeValueAsString(Map.of(
                    "leadId", outcome.lead().getId().toString(),
                    "status", outcome.lead().getStatus().name(),
                    "isNewLead", outcome.isNewLead()));
            return ToolExecutionOutcome.success(resultJson);
        } catch (LeadValidationException ex) {
            return ToolExecutionOutcome.failure(ex.getMessage());
        } catch (RuntimeException ex) {
            log.error(
                    "Lead capture tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Lead capture failed");
        }
    }
}
