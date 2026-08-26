package com.aiagent.platform.guardrail;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic, pattern-based PII/secret detection -- explicitly NOT a claim of perfect
 * detection (see the phase's own "do not pretend to provide perfect PII detection" requirement).
 * Covers the categories the phase names as a minimum: email addresses, phone numbers, payment
 * card numbers, government-ID-shaped numbers (US SSN pattern as the concrete example), and
 * secret/API-key-shaped tokens. False negatives ARE expected for PII in unusual formats, other
 * countries' government ID formats, or content deliberately obfuscated to evade these patterns --
 * this is a first line of defense, not a substitute for not putting real secrets in an LLM
 * response in the first place (see {@code SendEmailTool}/{@code TraceRedactor} for the
 * complementary "never let a secret reach this text at all" controls).
 *
 * <p>Never relies on frontend masking (see the phase's explicit requirement) -- this runs
 * server-side, before a response is ever persisted or sent, on every {@link
 * GuardrailEngine#evaluateOutput} call.
 */
@Component
public class PiiRedactor {

    private static final Pattern EMAIL = Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");
    /** Deliberately requires at least one separator between digit groups (space/dot/dash) or a leading "+" -- a bare, unseparated 10-digit run (e.g. a random ID or amount) is NOT treated as a phone number, trading a known false-negative gap for far fewer false positives on ordinary numbers/prices/dates (documented limitation, see the class Javadoc). */
    private static final Pattern PHONE = Pattern.compile("\\b(?:\\+\\d{1,3}[-. ]?)?(?:\\(\\d{2,4}\\)[-. ]?)?\\d{3,4}[-. ]\\d{3,4}(?:[-. ]\\d{2,4})?\\b");
    private static final Pattern CREDIT_CARD = Pattern.compile("\\b(?:\\d[ -]?){13,19}\\b");
    private static final Pattern SSN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern SECRET_TOKEN = Pattern.compile("\\b(?:sk-|pk_|AKIA|Bearer\\s+)[A-Za-z0-9_-]{10,}\\b");

    private record Category(String name, Pattern pattern, String placeholder) {
    }

    private static final List<Category> CATEGORIES = List.of(
            new Category("email", EMAIL, "[REDACTED_EMAIL]"),
            new Category("credit_card", CREDIT_CARD, "[REDACTED_CARD]"),
            new Category("ssn", SSN, "[REDACTED_ID]"),
            new Category("secret_token", SECRET_TOKEN, "[REDACTED_SECRET]"),
            new Category("phone", PHONE, "[REDACTED_PHONE]"));

    /** Never throws. Returns the input unchanged if nothing matched. Category order matters -- more specific patterns (email, card, SSN, secret) run before the deliberately loose phone pattern so a card/SSN embedded in otherwise phone-shaped digits is not double-matched incorrectly. */
    public String redact(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String result = text;
        for (Category category : CATEGORIES) {
            result = category.pattern().matcher(result).replaceAll(category.placeholder());
        }
        return result;
    }

    /** {@code true} the instant any category matches -- used to decide whether a BLOCK/ESCALATE action even applies, without needing to compute a full redaction first. */
    public boolean containsPii(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        for (Category category : CATEGORIES) {
            if (category.pattern().matcher(text).find()) {
                return true;
            }
        }
        return false;
    }
}
