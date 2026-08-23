package com.aiagent.platform.agent;

/** Thrown when an operation requires an ACTIVE agent (e.g. an LLM completion) but the agent is INACTIVE or ARCHIVED. */
public class AgentNotActiveException extends RuntimeException {

    public AgentNotActiveException() {
        super("This agent is not active");
    }
}
