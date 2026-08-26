package com.aiagent.platform.tool;

import com.aiagent.platform.guardrail.GuardrailContext;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.PolicyDecision;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.memory.MemoryService;
import com.aiagent.platform.memory.MemoryType;
import com.aiagent.platform.memory.MemoryUpsertResult;
import com.aiagent.platform.memory.MemoryValidationException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Saves (or updates) one durable fact about the current customer -- the single mechanism this
 * platform uses for BOTH explicit ("remember that my budget is 80 lakh") and volunteered
 * ("my budget is 80 lakh") memory, unified deliberately rather than built as two separate
 * pipelines: the model itself decides, from its own system-prompt guidance below plus ordinary
 * conversational judgment, when a piece of information is durable and worth remembering versus
 * transient chatter -- see the phase's own explicit "do not save every message as memory."
 * Reusing the tool-calling framework means this gets per-agent enablement, {@code
 * ToolPolicyEngine}, and audit posture for free, and adds zero extra LLM calls (no separate
 * extraction pipeline) -- the model decides as part of the completion it was already making.
 *
 * <p><strong>Security:</strong> the memory subject is built ONLY from {@link
 * ToolExecutionContext#visitorId()} (a trusted, server-resolved value -- see {@code
 * MemorySubjectRef}'s Javadoc) -- never from anything in {@code arguments}. {@code
 * organizationId}/{@code agentId} likewise always come from the trusted context, matching every
 * other tool in this codebase.
 */
@Component
public class SaveMemoryTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(SaveMemoryTool.class);
    private static final String NAME = "save_memory";

    private final MemoryService memoryService;
    private final GuardrailEngine guardrailEngine;
    private final ObjectMapper objectMapper;

    public SaveMemoryTool(MemoryService memoryService, GuardrailEngine guardrailEngine, ObjectMapper objectMapper) {
        this.memoryService = memoryService;
        this.guardrailEngine = guardrailEngine;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Save a durable fact about the current customer that would be useful in a FUTURE "
                        + "conversation -- e.g. their budget, preferred location, property type, appointment "
                        + "time preference, or a communication preference. Call this when the customer "
                        + "explicitly asks you to remember something, or when they clearly state a stable "
                        + "preference or requirement as part of the conversation. Do NOT call this for "
                        + "one-off, transient, or already-known information. If a fact changes (e.g. the "
                        + "customer updates their budget), call this again with the same key -- it replaces "
                        + "the old value, it does not create a duplicate.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "memoryType", Map.of(
                                        "type", "string",
                                        "description", "One of: " + memoryTypeNames() + ".",
                                        "enum", memoryTypeNames()),
                                "key", Map.of("type", "string", "description", "A short, stable identifier for this fact, e.g. \"budget\", \"preferred_location\", \"property_type\"."),
                                "value", Map.of("type", "string", "description", "The fact itself, in the customer's own terms, e.g. \"80 lakh\" or \"Gurgaon\".")),
                        "required", List.of("memoryType", "key", "value")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Save Memory", ToolCategory.MEMORY, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String memoryTypeText = arguments.path("memoryType").asString("");
        String key = arguments.path("key").asString(null);
        String value = arguments.path("value").asString(null);

        MemoryType memoryType;
        try {
            memoryType = MemoryType.valueOf(memoryTypeText.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return ToolExecutionOutcome.failure("memoryType must be one of: " + memoryTypeNames());
        }

        PolicyDecision guardrailDecision = guardrailEngine.evaluateMemoryWrite(
                GuardrailContext.forInput(context.organizationId(), context.agentId(), null, context.conversationId(), context.dryRun(), null), value);
        if (!guardrailDecision.isAllow()) {
            // Memory is trusted only as contextual data, never security context (see the phase's
            // own memory-guardrail rules) -- a value that looks like a secret/credential is never
            // durably remembered, regardless of how the model or customer phrased the request.
            return ToolExecutionOutcome.failure("This information can't be saved to memory.");
        }

        try {
            MemorySubjectRef subject = MemorySubjectRef.fromVisitorId(context.visitorId());
            MemoryUpsertResult result = memoryService.saveMemory(context.organizationId(), context.agentId(), subject, memoryType, key, value);
            String resultJson = objectMapper.writeValueAsString(Map.of(
                    "saved", true,
                    "created", result.created(),
                    "key", result.memory().getKey()));
            return ToolExecutionOutcome.success(resultJson);
        } catch (MemoryValidationException ex) {
            return ToolExecutionOutcome.failure(ex.getMessage());
        } catch (RuntimeException ex) {
            log.error(
                    "Save memory tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Saving this information failed");
        }
    }

    private static List<String> memoryTypeNames() {
        return Arrays.stream(MemoryType.values()).map(Enum::name).toList();
    }
}
