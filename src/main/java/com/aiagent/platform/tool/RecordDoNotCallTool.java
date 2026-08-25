package com.aiagent.platform.tool;

import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.voice.DoNotCallEntryRepository;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Records a do-not-call opt-out for the current caller -- see the phase's own explicit "if a
 * customer says 'do not call me again' the system must be able to record a DO_NOT_CALL state...
 * future outbound calls to that number must be blocked" requirement. Meaningful only over a
 * calling channel (Voice or WhatsApp); the phone number is derived exclusively from the trusted
 * {@link ToolExecutionContext#visitorId()} (never from anything in {@code arguments} or spoken
 * content), by stripping the SAME channel-identity prefix convention {@code
 * MemorySubjectRef#fromVisitorId} already uses -- kept deliberately general (any known calling-
 * channel prefix) rather than voice-specific, so this one tool works for both without a second
 * implementation.
 *
 * <p><strong>Security:</strong> once recorded, {@code OutboundCallPolicyService} rejects every
 * future outbound call to this number for this organization, unconditionally -- see the phase's
 * "do not attempt to override the opt-out" requirement. This tool can only ever opt OUT the
 * caller's own verified number, never any other number the model might be asked to supply.
 */
@Component
public class RecordDoNotCallTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(RecordDoNotCallTool.class);
    private static final String NAME = "record_do_not_call";
    private static final String WHATSAPP_PREFIX = "whatsapp:";
    private static final String VOICE_PREFIX = "voice:";

    private final DoNotCallEntryRepository doNotCallEntryRepository;
    private final ObjectMapper objectMapper;

    public RecordDoNotCallTool(DoNotCallEntryRepository doNotCallEntryRepository, ObjectMapper objectMapper) {
        this.doNotCallEntryRepository = doNotCallEntryRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Record that the current customer does not want to be called or messaged again. Call this "
                        + "ONLY when the customer clearly and explicitly asks to stop being called/contacted, "
                        + "e.g. \"don't call me again\" or \"stop calling me\". Never call this for any other "
                        + "reason.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(),
                        "required", List.of()));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Record Do Not Call", ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String phone = extractPhone(context.visitorId());
        if (phone == null) {
            return ToolExecutionOutcome.failure("This action is only available on a calling channel");
        }
        try {
            doNotCallEntryRepository.insertIfAbsent(context.organizationId(), phone, "Customer requested no further calls");
            return ToolExecutionOutcome.success(objectMapper.writeValueAsString(Map.of("recorded", true)));
        } catch (RuntimeException ex) {
            log.error(
                    "Record do-not-call tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(), context.agentId(), context.requestId(), ex);
            return ToolExecutionOutcome.failure("Recording this request failed");
        }
    }

    private String extractPhone(String visitorId) {
        if (visitorId == null) {
            return null;
        }
        if (visitorId.startsWith(VOICE_PREFIX)) {
            return visitorId.substring(VOICE_PREFIX.length());
        }
        if (visitorId.startsWith(WHATSAPP_PREFIX)) {
            return visitorId.substring(WHATSAPP_PREFIX.length());
        }
        return null;
    }
}
