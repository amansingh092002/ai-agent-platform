package com.aiagent.platform.agent;

/** Thrown when an agent doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design. */
public class AgentNotFoundException extends RuntimeException {

    public AgentNotFoundException() {
        super("Agent not found");
    }
}
