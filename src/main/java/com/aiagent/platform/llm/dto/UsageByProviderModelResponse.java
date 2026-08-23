package com.aiagent.platform.llm.dto;

public record UsageByProviderModelResponse(String provider, String model, long totalRequests, long totalTokens) {
}
