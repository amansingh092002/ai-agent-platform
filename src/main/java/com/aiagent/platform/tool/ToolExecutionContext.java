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
 */
public record ToolExecutionContext(UUID organizationId, UUID agentId, UUID conversationId, String visitorId, String requestId) {
}
