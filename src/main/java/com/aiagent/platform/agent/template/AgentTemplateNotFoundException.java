package com.aiagent.platform.agent.template;

/** Defensive only -- {@link AgentTemplateCatalog} currently has an entry for every {@link AgentTemplateKey} value, so this should never actually be thrown in practice. */
public class AgentTemplateNotFoundException extends RuntimeException {

    public AgentTemplateNotFoundException() {
        super("Agent template not found");
    }
}
