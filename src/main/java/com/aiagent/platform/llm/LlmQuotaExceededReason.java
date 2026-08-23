package com.aiagent.platform.llm;

/** Internal detail of why a request was rejected before calling the provider. Never exposed to the client -- the HTTP response always carries the same generic 429 + LLM_QUOTA_EXCEEDED code. */
public enum LlmQuotaExceededReason {
    NO_QUOTA_CONFIGURED,
    QUOTA_DISABLED,
    MONTHLY_TOKEN_LIMIT,
    MONTHLY_REQUEST_LIMIT,
    DAILY_REQUEST_LIMIT
}
