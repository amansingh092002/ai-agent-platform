package com.aiagent.platform.tool;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.llm.ToolDefinition;
import com.aiagent.platform.voice.PendingTransferRegistry;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Lets an agent hand a live conversation off to a human -- the immediate-handoff counterpart to
 * {@code ToolPolicyEngine}'s {@code REQUIRE_APPROVAL} pause-then-resume flow (see the phase's own
 * explicit "reuse existing Human-in-the-Loop / handoff architecture... do not create a second
 * human approval system" requirement: this tool does not introduce a second system, it is simply
 * a request the calling channel decides how to honor). Currently only meaningful over the Voice
 * channel, where {@code VoiceChatService} checks {@link PendingTransferRegistry} after every turn
 * and, if a transfer was requested and the organization's voice connection has a configured
 * transfer number, redirects the live call there via {@code TelephonyProvider#transferCall}. Over
 * every other channel this tool is simply not enabled -- calling it there would succeed but have
 * no visible effect, so {@code AgentToolService} should not offer it outside a voice-enabled
 * agent in practice.
 *
 * <p><strong>Security:</strong> this tool itself never contacts the telephony provider or decides
 * whether a transfer number exists -- it only records intent, keyed by the trusted {@link
 * ToolExecutionContext#conversationId()}. The actual transfer number is always resolved
 * server-side from {@code OrganizationVoiceConnection}, never from anything in {@code arguments}.
 */
@Component
public class TransferToHumanTool implements Tool {

    private static final String NAME = "transfer_to_human";

    private final PendingTransferRegistry pendingTransferRegistry;
    private final ObjectMapper objectMapper;
    private final OutcomeEventService outcomeEventService;

    public TransferToHumanTool(PendingTransferRegistry pendingTransferRegistry, ObjectMapper objectMapper, OutcomeEventService outcomeEventService) {
        this.pendingTransferRegistry = pendingTransferRegistry;
        this.objectMapper = objectMapper;
        this.outcomeEventService = outcomeEventService;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Request an immediate handoff of this conversation to a human team member. Use this when "
                        + "the customer explicitly asks to speak to a person, when you encounter a medical "
                        + "emergency or other safety-critical situation, or when you are repeatedly unable to "
                        + "understand or help the customer. After calling this, briefly and calmly let the "
                        + "customer know you're connecting them to someone who can help.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "reason", Map.of("type", "string", "description", "A short, internal reason for the handoff, e.g. \"customer requested human\" or \"possible medical emergency\".")),
                        "required", List.of()));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Transfer to Human", ToolCategory.UTILITY, ToolRiskLevel.LOW_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String reason = arguments.path("reason").asString(null);
        pendingTransferRegistry.requestTransfer(context.conversationId(), reason);
        // Never emitted during evaluation/replay (context.dryRun()) -- a dry-run turn is not a
        // real customer interaction and must never inflate real business-outcome analytics (see
        // OutcomeType's Javadoc and the phase's own "evaluation success != business outcome" rule).
        if (!context.dryRun()) {
            outcomeEventService.record(
                    context.organizationId(), context.agentId(), context.conversationId(), OutcomeType.HUMAN_HANDOFF, OutcomeStatus.SUCCESS,
                    OutcomeSourceType.CONVERSATION, context.conversationId(), null);
        }
        return ToolExecutionOutcome.success(
                objectMapper.writeValueAsString(Map.of("transferRequested", true)));
    }
}
