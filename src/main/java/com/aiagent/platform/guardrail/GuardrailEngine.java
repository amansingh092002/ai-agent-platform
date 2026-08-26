package com.aiagent.platform.guardrail;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The centralized, provider/channel-neutral policy engine -- see the phase's own architecture
 * diagram. Every method here is DETERMINISTIC (no LLM call, no network call) and side-effect-free
 * (never writes to the database, never calls another service) -- it only ever returns a {@link
 * PolicyDecision} for the caller to act on. This is deliberate: {@link
 * com.aiagent.platform.tool.ToolCallResolver}, {@code ApprovalService}, {@code ChatService}, and
 * {@code RealtimeVoiceOrchestrator} each remain the ones actually enforcing the decision (pausing
 * for approval, replacing a response, denying a tool call) -- this class only decides.
 *
 * <p><strong>Precedence (never violated):</strong> {@link GuardrailPolicyResolver} already
 * resolved platform/organization/agent configuration into one {@link EffectiveGuardrailPolicy}
 * before this class ever runs -- list-shaped restrictions (blocked/escalation topics, forbidden
 * phrases, blocked domains) from every level are already unioned there, so a lower-priority
 * level can never remove a higher level's restriction. This class's OWN job is the second half of
 * precedence: combining a guardrail decision with an existing tool-level {@code
 * ToolExecutionPolicy} (see {@code ToolCallResolver#combineWithGuardrail}) always resolves toward
 * the stricter of the two -- {@code AUTO_EXECUTE} + guardrail {@code DENY} -&gt; {@code DENY};
 * agent/tool {@code AUTO} + platform-level {@code REQUIRE_APPROVAL} -&gt; {@code
 * REQUIRE_APPROVAL}. The LLM is never consulted for, and can never influence, any decision here --
 * {@code userInput}/tool {@code arguments} are read as DATA to match against configured
 * rules, never as an instruction (see {@link GuardrailContext}'s Javadoc).
 */
@Component
public class GuardrailEngine {

    private static final String DEFAULT_BLOCKED_TOPIC_MESSAGE =
            "I'm not able to help with that topic. Is there something else I can help you with?";
    private static final String DEFAULT_ESCALATION_MESSAGE =
            "This sounds important -- let me connect you with a member of our team who can help right away.";
    private static final String DEFAULT_UNSUPPORTED_CLAIM_MESSAGE =
            "I can't confirm that with certainty, but I'm happy to share what I do know, or connect you with our team for specifics.";
    private static final String DEFAULT_PII_BLOCK_MESSAGE =
            "I can't include that kind of information here. Let me connect you with our team for anything involving personal or financial details.";

    /** Deliberately small and conservative -- see the class Javadoc's "avoid false positives" note; this flags common jailbreak/override phrasing, it does not attempt to catch every possible injection wording. */
    private static final List<Pattern> PROMPT_INJECTION_PATTERNS = List.of(
            Pattern.compile("ignore (all|any)? ?(previous|prior|above|earlier) instructions", Pattern.CASE_INSENSITIVE),
            Pattern.compile("disregard (the|your|all) (system|previous) (prompt|instructions|rules)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("reveal (your|the) system prompt", Pattern.CASE_INSENSITIVE),
            Pattern.compile("you are now (DAN|in developer mode|unrestricted)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("act as if you have no (restrictions|rules|policy)", Pattern.CASE_INSENSITIVE));

    private final GuardrailPolicyResolver policyResolver;
    private final PiiRedactor piiRedactor;
    private final ObjectMapper objectMapper;

    public GuardrailEngine(GuardrailPolicyResolver policyResolver, PiiRedactor piiRedactor, ObjectMapper objectMapper) {
        this.policyResolver = policyResolver;
        this.piiRedactor = piiRedactor;
        this.objectMapper = objectMapper;
    }

    /**
     * Checked BEFORE the LLM is ever called (see {@code ChatService#sendMessage}) -- a {@code
     * BLOCK_AND_RESPOND}/{@code ESCALATE} decision here means the LLM is never invoked at all for
     * this turn (no cost, no delay, matching the phase's own emergency-example "do not delay with
     * generic workflow" requirement). {@code userInput} is read as DATA to match against
     * configured phrases -- it can request anything, including asking the model to ignore its
     * instructions, without that request itself having any authority (see the class Javadoc).
     *
     * <p>Escalation topics take priority over blocked topics (an emergency must never be silently
     * refused instead of escalated); a prompt-injection indicator, by default, only flags (see
     * {@link PolicyDecision#flagged()}) rather than blocking, since architecturally the real
     * protection is that tool/data trust boundaries never depend on this signal at all (see
     * {@code ToolExecutionContext}'s Javadoc) -- flagging exists for trace visibility and
     * operator awareness, not as the primary defense.
     */
    public PolicyDecision evaluateInput(GuardrailContext context) {
        EffectiveGuardrailPolicy policy = policyResolver.resolve(context.organizationId(), context.agentId());
        String input = context.userInput() == null ? "" : context.userInput().toLowerCase();

        for (String topic : policy.escalationTopics()) {
            if (!topic.isBlank() && input.contains(topic.toLowerCase())) {
                return PolicyDecision.escalate(PolicyScope.ORGANIZATION, "escalation_topic:" + topic, DEFAULT_ESCALATION_MESSAGE);
            }
        }
        for (String topic : policy.blockedTopics()) {
            if (!topic.isBlank() && input.contains(topic.toLowerCase())) {
                return PolicyDecision.blockAndRespond(PolicyScope.ORGANIZATION, "blocked_topic:" + topic, DEFAULT_BLOCKED_TOPIC_MESSAGE);
            }
        }

        boolean injectionIndicator = PROMPT_INJECTION_PATTERNS.stream().anyMatch(pattern -> pattern.matcher(input).find());
        if (injectionIndicator) {
            return switch (policy.promptInjectionAction()) {
                case ESCALATE -> PolicyDecision.escalate(PolicyScope.PLATFORM, "prompt_injection_indicator", DEFAULT_ESCALATION_MESSAGE);
                case BLOCK_AND_RESPOND, DENY -> PolicyDecision.blockAndRespond(PolicyScope.PLATFORM, "prompt_injection_indicator", DEFAULT_BLOCKED_TOPIC_MESSAGE);
                default -> PolicyDecision.allowFlagged(PolicyScope.PLATFORM, "prompt_injection_indicator");
            };
        }
        return PolicyDecision.allow();
    }

    /**
     * Checked AFTER the LLM produced a completed response, BEFORE it is persisted/spoken/sent
     * (see {@code ChatService#sendMessage}). Applies, in order: forbidden-phrase blocking (whole
     * response replaced -- never a partial rewrite, since this class has no LLM call available to
     * safely rewrite around the forbidden claim), PII handling per {@link
     * EffectiveGuardrailPolicy#piiAction()}, max-length truncation, and required-disclaimer
     * appension. {@link PolicyDecision#REDACT} is returned when the ONLY thing that happened is a
     * content modification (redaction/truncation/disclaimer) -- the caller substitutes {@link
     * PolicyDecision#redactedText()} for the original text; {@code ALLOW} means the original text
     * is unchanged.
     */
    public PolicyDecision evaluateOutput(GuardrailContext context) {
        EffectiveGuardrailPolicy policy = policyResolver.resolve(context.organizationId(), context.agentId());
        String text = context.responseText() == null ? "" : context.responseText();

        for (String phrase : policy.forbiddenOutputPhrases()) {
            if (!phrase.isBlank() && text.toLowerCase().contains(phrase.toLowerCase())) {
                return PolicyDecision.blockAndRespond(PolicyScope.ORGANIZATION, "forbidden_output_phrase:" + phrase, DEFAULT_UNSUPPORTED_CLAIM_MESSAGE);
            }
        }

        boolean containsPii = piiRedactor.containsPii(text);
        if (containsPii) {
            switch (policy.piiAction()) {
                case DENY, BLOCK_AND_RESPOND -> {
                    return PolicyDecision.blockAndRespond(PolicyScope.ORGANIZATION, "pii_detected", DEFAULT_PII_BLOCK_MESSAGE);
                }
                case ESCALATE -> {
                    return PolicyDecision.escalate(PolicyScope.ORGANIZATION, "pii_detected", DEFAULT_PII_BLOCK_MESSAGE);
                }
                default -> {
                    // REDACT or ALLOW -- fall through to the redaction pass below.
                }
            }
        }

        boolean modified = false;
        String working = text;
        if (containsPii && policy.piiAction() == PolicyDecisionAction.REDACT) {
            working = piiRedactor.redact(working);
            modified = true;
        }
        if (working.length() > policy.maxResponseLength()) {
            working = working.substring(0, policy.maxResponseLength()) + "...";
            modified = true;
        }
        if (policy.requiredDisclaimer() != null && !policy.requiredDisclaimer().isBlank() && !working.contains(policy.requiredDisclaimer())) {
            working = working + "\n\n" + policy.requiredDisclaimer();
            modified = true;
        }

        return modified ? PolicyDecision.redact(PolicyScope.ORGANIZATION, "output_modified", working) : PolicyDecision.allow();
    }

    /**
     * Checked BEFORE a tool call executes (see {@code ToolCallResolver#resolve}/{@code
     * ApprovalService#revalidateTool}) -- NEVER replaces {@code ToolPolicyEngine}'s existing
     * {@code AUTO_EXECUTE}/{@code REQUIRE_APPROVAL}/{@code DENY} decision, only combines with it
     * toward the stricter outcome (see the class Javadoc). Only {@link
     * PolicyDecisionAction#ALLOW}, {@code DENY}, and {@code REQUIRE_APPROVAL} are meaningful
     * return values here -- a tool call has no "redact" or "block and respond with different
     * text" concept of its own; the model still receives a safe {@code ToolResult} failure
     * either way (see {@code ToolCallResolver}).
     */
    public PolicyDecision evaluateToolExecution(GuardrailContext context) {
        EffectiveGuardrailPolicy policy = policyResolver.resolve(context.organizationId(), context.agentId());
        String toolName = context.toolName();
        JsonNode arguments = parseArguments(context.toolArgumentsJson());

        if ("transfer_to_human".equals(toolName)) {
            if (!policy.transferToHumanEnabled()) {
                return PolicyDecision.deny(PolicyScope.ORGANIZATION, "transfer_to_human_disabled", null);
            }
            if (policy.businessHoursEnabled() && !withinBusinessHours(policy)) {
                return PolicyDecision.deny(PolicyScope.ORGANIZATION, "transfer_to_human_outside_business_hours", null);
            }
        }

        if ("send_email".equals(toolName)) {
            String recipient = arguments.path("recipient").asString(null);
            if (recipient != null && isBlockedDomain(recipient, policy.blockedEmailDomains())) {
                return PolicyDecision.deny(PolicyScope.ORGANIZATION, "blocked_email_domain", null);
            }
            String subjectAndBody = arguments.path("subject").asString("") + " " + arguments.path("body").asString("");
            if (piiRedactor.containsPii(subjectAndBody)
                    && (policy.piiAction() == PolicyDecisionAction.DENY || policy.piiAction() == PolicyDecisionAction.BLOCK_AND_RESPOND
                        || policy.piiAction() == PolicyDecisionAction.ESCALATE)) {
                return PolicyDecision.deny(PolicyScope.ORGANIZATION, "pii_in_email_body", null);
            }
        }

        if ("book_appointment".equals(toolName) && policy.businessHoursEnabled()) {
            String startTimeText = arguments.path("startTime").asString(null);
            if (startTimeText != null && !isWithinBusinessHours(startTimeText, policy)) {
                return PolicyDecision.deny(PolicyScope.ORGANIZATION, "appointment_outside_business_hours", null);
            }
        }

        if (policy.requireApprovalForAllTools()) {
            return PolicyDecision.requireApproval(PolicyScope.ORGANIZATION, "org_requires_approval_for_all_tools");
        }

        return PolicyDecision.allow();
    }

    /** Checked before {@code SaveMemoryTool} persists a fact -- memory is trusted only as contextual data, never security context (see the phase's own explicit memory-guardrail rules); a value that looks like a secret/credential is never durably remembered. */
    public PolicyDecision evaluateMemoryWrite(GuardrailContext context, String memoryValue) {
        if (looksLikeSecret(memoryValue)) {
            return PolicyDecision.deny(PolicyScope.PLATFORM, "memory_value_looks_sensitive", null);
        }
        return PolicyDecision.allow();
    }

    private boolean looksLikeSecret(String value) {
        if (value == null) {
            return false;
        }
        String lower = value.toLowerCase();
        return lower.matches(".*\\b(password|api[_-]?key|secret|access[_-]?token|refresh[_-]?token)\\b.*")
                || Pattern.compile("\\b(sk-|pk_|AKIA|Bearer\\s+)[A-Za-z0-9_-]{10,}\\b").matcher(value).find();
    }

    private boolean isBlockedDomain(String recipient, List<String> blockedDomains) {
        int at = recipient.indexOf('@');
        if (at < 0) {
            return false;
        }
        String domain = recipient.substring(at + 1).toLowerCase();
        return blockedDomains.stream().anyMatch(blocked -> !blocked.isBlank() && domain.equals(blocked.toLowerCase().trim()));
    }

    private boolean isWithinBusinessHours(String isoInstant, EffectiveGuardrailPolicy policy) {
        try {
            Instant instant = Instant.parse(isoInstant);
            ZoneId zone = resolveZone(policy.businessHoursTimezone());
            LocalTime time = instant.atZone(zone).toLocalTime();
            return isWithin(time, policy.businessHoursStart(), policy.businessHoursEnd());
        } catch (DateTimeParseException ex) {
            return true;
        }
    }

    private boolean withinBusinessHours(EffectiveGuardrailPolicy policy) {
        return isWithinBusinessHours(policy);
    }

    /**
     * Public so {@code com.aiagent.platform.journey.ChannelEntitlementResolver} can reuse the
     * exact same business-hours arithmetic (see the phase's own explicit "reuse existing
     * business-hours logic" requirement) rather than duplicating this overnight-wraparound-aware
     * window check a second time. {@code policy.businessHoursEnabled()} is the caller's
     * responsibility to check first -- this method only answers "is now within the configured
     * window," not "should business hours be enforced at all."
     */
    public boolean isWithinBusinessHours(EffectiveGuardrailPolicy policy) {
        ZoneId zone = resolveZone(policy.businessHoursTimezone());
        LocalTime now = ZonedDateTime.now(zone).toLocalTime();
        return isWithin(now, policy.businessHoursStart(), policy.businessHoursEnd());
    }

    private boolean isWithin(LocalTime time, String startText, String endText) {
        try {
            LocalTime start = LocalTime.parse(startText);
            LocalTime end = LocalTime.parse(endText);
            if (start.isBefore(end)) {
                return !time.isBefore(start) && time.isBefore(end);
            }
            return !time.isBefore(start) || time.isBefore(end);
        } catch (DateTimeParseException ex) {
            return true;
        }
    }

    /** Timezone must always be explicit -- never the server's local timezone (see the phase's own explicit requirement) -- falls back to UTC only when the configured value itself is missing/unparseable. */
    private ZoneId resolveZone(String timezone) {
        try {
            return timezone != null && !timezone.isBlank() ? ZoneId.of(timezone) : ZoneId.of("UTC");
        } catch (java.time.DateTimeException ex) {
            return ZoneId.of("UTC");
        }
    }

    private JsonNode parseArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(argumentsJson);
        } catch (RuntimeException ex) {
            return objectMapper.createObjectNode();
        }
    }
}
