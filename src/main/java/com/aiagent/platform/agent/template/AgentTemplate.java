package com.aiagent.platform.agent.template;

import java.util.List;

/**
 * A vertical's suggested starting configuration -- suggested name, system prompt, default tools,
 * default policies/workflow hints, and suggested voice behavior. Deliberately PURE DATA: nothing
 * here forks {@code AgentRuntime}, the voice engine, or any tool -- see {@link
 * AgentTemplateCatalog}'s Javadoc for exactly how (and how little) this ever touches other
 * packages. {@link #defaultToolNames} lists the platform's own real tool names (see {@code
 * com.aiagent.platform.tool}'s {@code NAME} constants) -- the frontend is expected to pre-check
 * these when a template is picked, but assignment still goes through the existing, unmodified
 * agent-tool-assignment endpoint, never a new write path.
 */
public record AgentTemplate(
        AgentTemplateKey key,
        String displayName,
        String description,
        String suggestedAgentName,
        String suggestedSystemPrompt,
        List<String> defaultToolNames,
        List<String> defaultPolicies,
        List<String> defaultWorkflowHints,
        VoiceDefaults voiceDefaults) {

    /**
     * Suggested {@code AgentVoiceConfig} field values -- plain primitives, not the {@code voice}
     * package's own entity/enum types, so this record (and the {@code agent} package that owns
     * it) never depends on {@code voice} (which already depends on {@code agent} -- see {@code
     * VoicePlanUsageService}'s Javadoc for the identical one-way-dependency precedent). The
     * frontend fetches these purely as suggested defaults to pre-fill the voice-config form; the
     * actual save still goes through the existing {@code PUT .../voice-config} endpoint.
     */
    public record VoiceDefaults(
            String greeting,
            String language,
            String fallbackMessage,
            String businessHoursStart,
            String businessHoursEnd,
            String businessHoursTimezone,
            String afterHoursBehavior,
            int maxCallDurationSeconds) {
    }
}
