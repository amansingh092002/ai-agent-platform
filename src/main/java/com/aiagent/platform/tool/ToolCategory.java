package com.aiagent.platform.tool;

/** Coarse admin/frontend grouping for a {@link Tool} -- display-only, never sent to an LLM provider (see {@link ToolDefinition}, which stays provider-neutral and carries no category). */
public enum ToolCategory {
    KNOWLEDGE,
    COMMUNICATION,
    CRM,
    CALENDAR,
    LEAD_MANAGEMENT,
    UTILITY,
    MEMORY
}
