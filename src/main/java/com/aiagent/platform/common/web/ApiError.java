package com.aiagent.platform.common.web;

import java.time.Instant;

/**
 * Uniform error body for all API error responses. Never carries internal exception details or
 * stack traces. {@code errorCode} is null except where a machine-readable code is genuinely
 * useful (e.g. {@code LLM_QUOTA_EXCEEDED}). {@code requestId} is the same {@code X-Request-Id}
 * value also present on the response header (see {@link CorrelationIdFilter}) -- included in
 * the body too so it survives being copy-pasted out of a bug report without the headers.
 */
public record ApiError(int status, String message, String errorCode, Instant timestamp, String requestId) {
}
