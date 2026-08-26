package com.aiagent.platform.tool;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.email.EmailMessage;
import com.aiagent.platform.email.EmailProvider;
import com.aiagent.platform.email.EmailSendResult;
import com.aiagent.platform.llm.ToolDefinition;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Sends one email on behalf of the organization -- the ONLY action-type tool in this codebase
 * that reaches outside the platform to communicate with a third party directly (as opposed to
 * synchronizing data, like the CRM tools). Deliberately constrained input (recipient/subject/
 * body only -- see {@code EmailMessage}'s Javadoc): the model may choose WHAT to say and WHO to
 * send it to (from what the customer provided in conversation), but never the sender identity, an
 * attachment, or a raw header -- those risks (spoofing, header injection, arbitrary attachments)
 * are structurally impossible here because {@link EmailMessage} has no fields for them at all,
 * not because of a runtime check that could be bypassed.
 *
 * <p><strong>Risk/policy:</strong> {@link #metadata} classifies this {@code HIGH_RISK}, which
 * {@code ToolPolicyEngine} defaults to {@code REQUIRE_APPROVAL} -- sending external communication
 * is exactly the kind of costlier-to-reverse, real-business-impact action that classification
 * exists for (see {@code ToolRiskLevel}'s Javadoc). An organization may override this to {@code
 * AUTO_EXECUTE} per agent, like any other tool.
 *
 * <p><strong>Validation (defense in depth, not the only place):</strong> a plausible single
 * recipient address, and subject/body length caps ({@code app.email.max-subject-length}/{@code
 * app.email.max-body-length}) -- both configurable, both defending against a degenerate or
 * adversarial tool call producing an oversized message, not against a genuinely malicious model
 * (which this platform does not defend against at the tool-argument level alone -- see {@code
 * ToolExecutionContext}'s Javadoc on why authorization never comes from arguments).
 */
@Component
public class SendEmailTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(SendEmailTool.class);
    private static final String NAME = "send_email";

    /** Deliberately simple: good enough to catch obviously malformed input, matching {@code LeadService}'s own established email-validation precedent. Also rejects any embedded CR/LF (defense in depth against header injection, even though {@code MimeMessageHelper} already encodes these safely). */
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final EmailProvider emailProvider;
    private final ObjectMapper objectMapper;
    private final OutcomeEventService outcomeEventService;
    private final int maxSubjectLength;
    private final int maxBodyLength;

    public SendEmailTool(
            EmailProvider emailProvider,
            ObjectMapper objectMapper,
            OutcomeEventService outcomeEventService,
            @Value("${app.email.max-subject-length:200}") int maxSubjectLength,
            @Value("${app.email.max-body-length:5000}") int maxBodyLength) {
        this.emailProvider = emailProvider;
        this.objectMapper = objectMapper;
        this.outcomeEventService = outcomeEventService;
        this.maxSubjectLength = maxSubjectLength;
        this.maxBodyLength = maxBodyLength;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(
                NAME,
                "Send an email to the customer. Use this only when the customer has explicitly asked to "
                        + "receive something by email (e.g. a brochure, confirmation, or summary) and has "
                        + "provided their email address. Never invent a recipient address; never send "
                        + "unsolicited email.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "recipient", Map.of("type", "string", "description", "The customer's email address, exactly as they provided it."),
                                "subject", Map.of("type", "string", "description", "A short, clear subject line."),
                                "body", Map.of("type", "string", "description", "The plain-text email body.")),
                        "required", List.of("recipient", "subject", "body")));
    }

    @Override
    public ToolMetadata metadata() {
        return new ToolMetadata("Send Email", ToolCategory.COMMUNICATION, ToolRiskLevel.HIGH_RISK, false, null);
    }

    @Override
    public ToolExecutionOutcome execute(JsonNode arguments, ToolExecutionContext context) {
        String recipient = arguments.path("recipient").asString(null);
        String subject = arguments.path("subject").asString(null);
        String body = arguments.path("body").asString(null);

        if (recipient == null || !EMAIL_PATTERN.matcher(recipient).matches() || containsLineBreak(recipient)) {
            return ToolExecutionOutcome.failure("recipient must be a valid email address");
        }
        if (subject == null || subject.isBlank()) {
            return ToolExecutionOutcome.failure("subject must not be blank");
        }
        if (subject.length() > maxSubjectLength) {
            return ToolExecutionOutcome.failure("subject must be at most " + maxSubjectLength + " characters");
        }
        if (body == null || body.isBlank()) {
            return ToolExecutionOutcome.failure("body must not be blank");
        }
        if (body.length() > maxBodyLength) {
            return ToolExecutionOutcome.failure("body must be at most " + maxBodyLength + " characters");
        }

        if (context.dryRun()) {
            return ToolExecutionOutcome.success(objectMapper.writeValueAsString(Map.of("sent", true, "simulated", true)));
        }

        try {
            EmailSendResult result = emailProvider.sendEmail(new EmailMessage(recipient, subject, body));
            if (!result.success()) {
                return ToolExecutionOutcome.failure(result.errorMessage());
            }
            // sourceId=conversationId, since no persisted "sent email" entity exists with its own
            // id -- this means at most ONE EMAIL_SENT outcome is ever counted per conversation in
            // V1 (see the idempotency constraint on outcome_events); documented as a known
            // limitation rather than fabricating a per-send identifier.
            outcomeEventService.record(
                    context.organizationId(), context.agentId(), context.conversationId(), OutcomeType.EMAIL_SENT, OutcomeStatus.SUCCESS,
                    OutcomeSourceType.CONVERSATION, context.conversationId(), null);
            String resultJson = objectMapper.writeValueAsString(Map.of("sent", true));
            return ToolExecutionOutcome.success(resultJson);
        } catch (RuntimeException ex) {
            log.error(
                    "Send email tool failed organizationId={} agentId={} requestId={}",
                    context.organizationId(),
                    context.agentId(),
                    context.requestId(),
                    ex);
            return ToolExecutionOutcome.failure("Sending the email failed");
        }
    }

    private boolean containsLineBreak(String value) {
        return value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0;
    }
}
