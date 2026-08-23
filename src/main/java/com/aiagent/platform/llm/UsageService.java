package com.aiagent.platform.llm;

import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.llm.dto.UsageByAgentResponse;
import com.aiagent.platform.llm.dto.UsageByProviderModelResponse;
import com.aiagent.platform.llm.dto.UsageRecordResponse;
import com.aiagent.platform.llm.dto.UsageSummaryResponse;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only usage reporting over the same {@link LlmUsageRecord} table {@code LlmUsageGuard}
 * writes to -- this class never writes usage data and never duplicates quota-checking logic,
 * only aggregates what already exists. Every aggregate (totals, both group-by breakdowns) is
 * computed in the database via {@link LlmUsageRecordRepository}; nothing is summed in Java.
 */
@Service
public class UsageService {

    private final OrganizationMembershipService organizationMembershipService;
    private final LlmUsageRecordRepository usageRecordRepository;

    public UsageService(
            OrganizationMembershipService organizationMembershipService, LlmUsageRecordRepository usageRecordRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.usageRecordRepository = usageRecordRepository;
    }

    @Transactional(readOnly = true)
    public UsageSummaryResponse getUsage(
            UUID organizationId,
            Long userId,
            LocalDateTime from,
            LocalDateTime to,
            UUID agentId,
            LlmProviderType provider,
            String model,
            Pageable pageable) {
        organizationMembershipService.getActiveMembership(organizationId, userId);

        UsageAggregateProjection aggregate = usageRecordRepository.aggregate(
                organizationId, from, to, agentId, provider, model, UsageRequestStatus.SUCCESS, UsageRequestStatus.FAILURE);

        var byAgent = usageRecordRepository.aggregateByAgent(organizationId, from, to, agentId, provider, model).stream()
                .map(row -> new UsageByAgentResponse(row.getAgentId(), row.getTotalRequests(), row.getTotalTokens()))
                .toList();

        var byProviderModel = usageRecordRepository
                .aggregateByProviderModel(organizationId, from, to, agentId, provider, model)
                .stream()
                .map(row -> new UsageByProviderModelResponse(
                        row.getProvider().name(), row.getModel(), row.getTotalRequests(), row.getTotalTokens()))
                .toList();

        Page<LlmUsageRecord> records = usageRecordRepository.search(organizationId, from, to, agentId, provider, model, pageable);

        return new UsageSummaryResponse(
                aggregate.getTotalRequests(),
                aggregate.getSuccessfulRequests(),
                aggregate.getFailedRequests(),
                aggregate.getTotalInputTokens(),
                aggregate.getTotalOutputTokens(),
                aggregate.getTotalTokens(),
                byAgent,
                byProviderModel,
                PageResponse.of(records, this::toRecordResponse));
    }

    private UsageRecordResponse toRecordResponse(LlmUsageRecord record) {
        return new UsageRecordResponse(
                record.getId(),
                record.getAgentId(),
                record.getProvider().name(),
                record.getModel(),
                record.getInputTokens(),
                record.getOutputTokens(),
                record.getTotalTokens(),
                record.getStatus().name(),
                record.getCreatedAt());
    }
}
