package com.aiagent.platform.knowledge;

/** Thrown when a knowledge base doesn't exist, or exists but doesn't belong to the organization scoping the request -- indistinguishable, by design, matching {@code AgentNotFoundException}. */
public class KnowledgeBaseNotFoundException extends RuntimeException {

    public KnowledgeBaseNotFoundException() {
        super("Knowledge base not found");
    }
}
