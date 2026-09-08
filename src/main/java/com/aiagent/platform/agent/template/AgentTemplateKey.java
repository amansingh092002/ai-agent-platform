package com.aiagent.platform.agent.template;

/**
 * The closed set of templates this phase ships -- see {@link AgentTemplateCatalog}'s Javadoc for
 * why this is a small, static, hand-picked set rather than an open, extensible template
 * marketplace. Phase R3 added the five function-based ("what job does this AI Employee do")
 * templates alongside the two original industry-vertical ones -- both axes are valid starting
 * points, and adding a new one of either kind means adding one more entry here plus one catalog
 * entry, never touching the builder, {@code AgentRuntime}, or any tool.
 */
public enum AgentTemplateKey {
    GENERIC,
    HEALTHCARE_RECEPTIONIST,
    REAL_ESTATE_SALES,
    SALES,
    CUSTOMER_SUPPORT,
    LEAD_QUALIFICATION,
    APPOINTMENT_SETTER,
    FOLLOW_UP
}
