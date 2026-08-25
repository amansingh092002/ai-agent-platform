package com.aiagent.platform.trace;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The ONE shared secret-redaction utility for everything Phase L persists (tool-call arguments/
 * results, provider error text, free-form metadata) -- generalizes the same fragment-matching
 * approach {@code ApprovalService#redactSensitiveFields} already established for approval
 * arguments, so the platform has one redaction policy rather than two independently-maintained
 * copies. Covers, at minimum, the phase's own required fragment set plus the approval system's
 * pre-existing set.
 *
 * <p>Best-effort by design: malformed JSON is truncated and returned as plain text rather than
 * failing the trace write over a cosmetic concern -- a trace is observability, never a source of
 * business-critical data (see {@code TraceRecorder}'s Javadoc).
 */
@Component
public class TraceRedactor {

    private static final Set<String> SENSITIVE_KEY_FRAGMENTS = Set.of(
            "password", "secret", "apikey", "api_key", "token", "authorization", "clientsecret", "client_secret",
            "refreshtoken", "refresh_token", "accesstoken", "access_token", "ssn", "creditcard", "credit_card", "cvv");

    private static final int MAX_LENGTH = 1000;

    private final ObjectMapper objectMapper;

    public TraceRedactor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Redacts sensitive-looking fields if {@code value} is a JSON object, then truncates. Safe to call on any string, JSON or not -- never throws. */
    public String redactAndTruncate(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String redacted = tryRedactJsonObject(value);
        return truncate(redacted);
    }

    private String tryRedactJsonObject(String value) {
        try {
            JsonNode node = objectMapper.readTree(value);
            if (!(node instanceof ObjectNode objectNode)) {
                return value;
            }
            for (String field : List.copyOf(objectNode.propertyNames())) {
                String lower = field.toLowerCase();
                if (SENSITIVE_KEY_FRAGMENTS.stream().anyMatch(lower::contains)) {
                    objectNode.put(field, "[REDACTED]");
                }
            }
            return objectMapper.writeValueAsString(objectNode);
        } catch (RuntimeException ex) {
            return value;
        }
    }

    private String truncate(String value) {
        return value.length() > MAX_LENGTH ? value.substring(0, MAX_LENGTH) + "..." : value;
    }
}
