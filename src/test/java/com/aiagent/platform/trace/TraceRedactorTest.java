package com.aiagent.platform.trace;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Plain unit test -- no Spring context. Covers the phase's minimum required fragment set (authorization, apiKey, token, password, secret, clientSecret, refreshToken, accessToken) plus non-JSON/malformed-input safety. */
class TraceRedactorTest {

    private final TraceRedactor redactor = new TraceRedactor(JsonMapper.builder().build());

    @Test
    void redactsEveryRequiredSensitiveFragmentCaseInsensitively() {
        String json = "{\"Authorization\":\"Bearer xyz\",\"apiKey\":\"sk-123\",\"token\":\"abc\",\"password\":\"hunter2\","
                + "\"secret\":\"s\",\"clientSecret\":\"cs\",\"refreshToken\":\"rt\",\"accessToken\":\"at\",\"note\":\"keep me\"}";

        String redacted = redactor.redactAndTruncate(json);

        assertThat(redacted).doesNotContain("Bearer xyz", "sk-123", "hunter2", "\"s\"", "\"cs\"", "\"rt\"", "\"at\"");
        assertThat(redacted).contains("[REDACTED]").contains("keep me");
    }

    @Test
    void leavesNonSensitiveFieldsUntouched() {
        String json = "{\"customerName\":\"Jane\",\"note\":\"Interested in 3BHK\"}";

        String redacted = redactor.redactAndTruncate(json);

        assertThat(redacted).contains("Jane").contains("Interested in 3BHK").doesNotContain("[REDACTED]");
    }

    @Test
    void nonJsonInputIsReturnedAsPlainTextRatherThanFailing() {
        assertThat(redactor.redactAndTruncate("just some plain text")).isEqualTo("just some plain text");
    }

    @Test
    void nullAndBlankInputPassThroughUnchanged() {
        assertThat(redactor.redactAndTruncate(null)).isNull();
        assertThat(redactor.redactAndTruncate("")).isEmpty();
    }

    @Test
    void oversizedInputIsTruncated() {
        String longValue = "x".repeat(2000);

        String result = redactor.redactAndTruncate(longValue);

        assertThat(result).hasSize(1003).endsWith("...");
    }
}
