package com.aiagent.platform.agent;

/** Thrown when a status change is attempted on an agent that is already ARCHIVED -- archived is a terminal state (Production Hardening Phase 6). */
public class AgentArchivedException extends RuntimeException {

    public AgentArchivedException() {
        super("This agent is archived and its status can no longer be changed");
    }
}
