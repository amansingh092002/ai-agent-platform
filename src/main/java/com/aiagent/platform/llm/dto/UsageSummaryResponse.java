package com.aiagent.platform.llm.dto;

import com.aiagent.platform.common.web.PageResponse;
import java.util.List;

/**
 * {@code totalRequests}/{@code successfulRequests}/{@code failedRequests}/token sums and both
 * group-by breakdowns are computed entirely in the database (see {@code
 * LlmUsageRecordRepository#aggregate}); {@code records} is the same filtered result set as raw,
 * paginated rows for drill-down -- never the full matching set loaded at once.
 */
public record UsageSummaryResponse(
        long totalRequests,
        long successfulRequests,
        long failedRequests,
        long totalInputTokens,
        long totalOutputTokens,
        long totalTokens,
        List<UsageByAgentResponse> byAgent,
        List<UsageByProviderModelResponse> byProviderModel,
        PageResponse<UsageRecordResponse> records) {
}
