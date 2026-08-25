package com.aiagent.platform.memory;

/**
 * Where a memory came from. Only {@link #CONVERSATION} exists in V1 -- both an explicit ("remember
 * that...") and a volunteered-in-passing fact are the same source (the customer, in this chat) --
 * kept as its own enum (rather than a hardcoded literal) so a future source (e.g. an imported
 * CRM record, a manual admin entry) does not require a schema change.
 */
public enum MemorySource {
    CONVERSATION
}
