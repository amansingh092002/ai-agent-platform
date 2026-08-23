package com.aiagent.platform.llm;

/** Thrown by {@link LlmUsageGuard} when a request must be rejected before ever calling an {@link LlmProvider}. Maps to HTTP 429 with error code {@value #ERROR_CODE}. */
public class LlmQuotaExceededException extends RuntimeException {

    public static final String ERROR_CODE = "LLM_QUOTA_EXCEEDED";

    private final LlmQuotaExceededReason reason;

    public LlmQuotaExceededException(LlmQuotaExceededReason reason) {
        super("LLM usage quota exceeded");
        this.reason = reason;
    }

    public LlmQuotaExceededReason getReason() {
        return reason;
    }
}
