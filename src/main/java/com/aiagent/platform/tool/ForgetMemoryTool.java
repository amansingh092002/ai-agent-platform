package com.aiagent.platform.tool;

import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.memory.MemoryService;
import com.aiagent.platform.memory.MemoryType;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Deletes previously saved memory about the current customer -- the user-facing "forget this
 * information" / "clear conversation memory" mechanism (see the phase's own explicit
 * requirement). Two modes: a specific {@code memoryType}+{@code key} deletes just that one fact;
 * omitting both deletes EVERYTHING remembered about this customer for this agent -- call this
 * broad form only when the customer clearly asks to forget everything, not merely one fact.
 *
 * <p><strong>Security:</strong> same trust boundary as {@link SaveMemoryTool} -- the subject is
 * built only from {@link ToolExecutionContext#visitorId()}, never from {@code arguments}, so a
 * customer can only ever delete their OWN remembered facts, never another customer's.
 */
@Component
public class ForgetMemoryTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(ForgetMemoryTool.class);
    private static final String NAME = "forget_memory";

    private final MemoryService memoryService;
    private final ObjectMapper objectMapper;

    public ForgetMemoryTool(MemoryService memoryService, ObjectMapper objectMapper) {
        this.memoryService = memoryService;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Delete previously saved information about the current customer, when they ask you to "
                        + "forget, remove, or correct something you remembered. Provide memoryType and key to "
                        + "delete one specific fact; omit both only if the customer clearly asks you to forget "
                        + "everything you know about them.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "memoryType", Map.of("type", "string", "description", "One of: " + memoryTypeNames() + ". Omit along with key to forget everything.", "enum", memoryTypeNames()),
                                "key", Map.of("type", "string", "description", "The key of the specific fact to forget, e.g. \"budget\". Omit along with memoryType to forget everything.")),
                        "required", List.of()));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Forget Memory", ToolCategory.MEMORY, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String memoryTypeText = arguments.path("memoryType").asString(null);
        String key = arguments.path("key").asString(null);
        MemorySubjectRef subject = MemorySubjectRef.fromVisitorId(context.visitorId());

        try {
            if ((memoryTypeText == null || memoryTypeText.isBlank()) && (key == null || key.isBlank())) {
                int deleted = memoryService.deleteAllMemory(context.agentId(), subject);
                return ToolExecutionOutcome.success(
                        objectMapper.writeValueAsString(Map.of("forgotten", true, "count", deleted)));
            }

            if (memoryTypeText == null || key == null || key.isBlank()) {
                return ToolExecutionOutcome.failure("Provide both memoryType and key to forget one specific fact, or neither to forget everything.");
            }

            MemoryType memoryType;
            try {
                memoryType = MemoryType.valueOf(memoryTypeText.trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                return ToolExecutionOutcome.failure("memoryType must be one of: " + memoryTypeNames());
            }

            int deleted = memoryService.deleteMemory(context.agentId(), subject, memoryType, key);
            return ToolExecutionOutcome.success(
                    objectMapper.writeValueAsString(Map.of("forgotten", deleted > 0, "count", deleted)));
        } catch (RuntimeException ex) {
            log.error(
                    "Forget memory tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Forgetting this information failed");
        }
    }

    private static List<String> memoryTypeNames() {
        return Arrays.stream(MemoryType.values()).map(Enum::name).toList();
    }
}
