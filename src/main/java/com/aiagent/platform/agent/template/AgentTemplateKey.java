package com.aiagent.platform.agent.template;

/**
 * The minimal, closed set of industry-neutral vertical templates this phase ships -- see {@link
 * AgentTemplateCatalog}'s Javadoc for why this is deliberately small (two real verticals plus a
 * neutral baseline) rather than an open, extensible template marketplace.
 */
public enum AgentTemplateKey {
    GENERIC,
    HEALTHCARE_RECEPTIONIST,
    REAL_ESTATE_SALES
}
