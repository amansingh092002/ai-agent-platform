package com.aiagent.platform.tool;

import java.util.UUID;

/**
 * The only source of truth a {@link Tool} may use to scope its own work -- built exclusively from
 * values {@code AgentRuntime} already resolved from the authenticated/request context (the agent
 * and conversation this turn actually belongs to), never from anything the LLM said.
 *
 * <p><strong>Security rule (do not weaken):</strong> a {@link Tool} implementation must use
 * {@link #organizationId()}/{@link #agentId()} from THIS object for every authorization/scoping
 * decision, and must never read an organization/agent/permission value out of its own {@code
 * arguments}. LLM-generated tool arguments are untrusted data, not a source of authorization --
 * see {@code KnowledgeSearchTool} for the pattern every tool must follow.
 *
 * <p><strong>{@link #dryRun} (Phase L, evaluation/replay safety):</strong> {@code true} only when
 * this call is running as part of an evaluation case or a replay -- never during a real customer
 * conversation on any channel. A tool with a genuine, costly, or hard-to-reverse external side
 * effect (booking a real calendar slot, sending a real email, writing a real CRM record) MUST
 * check this flag first and, if {@code true}, return a clearly-labeled simulated success instead
 * of performing the real action -- see {@code BookAppointmentTool}/{@code SendEmailTool}/{@code
 * AddCrmNoteTool}/{@code LeadCaptureTool}. A tool with no such effect (memory, knowledge search,
 * transfer-to-human with no live call) is free to ignore this flag entirely. The 5-arg
 * constructor below preserves every pre-existing caller's exact behavior ({@code dryRun=false}).
 */
public record ToolExecutionContext(UUID organizationId, UUID agentId, UUID conversationId, String visitorId, String requestId, boolean dryRun) {

    public ToolExecutionContext(UUID organizationId, UUID agentId, UUID conversationId, String visitorId, String requestId) {
        this(organizationId, agentId, conversationId, visitorId, requestId, false);
    }
}
