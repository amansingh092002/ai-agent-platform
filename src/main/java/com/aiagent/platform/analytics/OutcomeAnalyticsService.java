package com.aiagent.platform.analytics;

import com.aiagent.platform.analytics.dto.AgentBreakdownResponse;
import com.aiagent.platform.analytics.dto.ChannelBreakdownResponse;
import com.aiagent.platform.analytics.dto.CostAnalyticsResponse;
import com.aiagent.platform.analytics.dto.FunnelResponse;
import com.aiagent.platform.analytics.dto.OutcomeEventResponse;
import com.aiagent.platform.analytics.dto.OutcomeSummaryResponse;
import com.aiagent.platform.analytics.dto.OutcomeValueConfigResponse;
import com.aiagent.platform.analytics.dto.PolicyInteractionResponse;
import com.aiagent.platform.analytics.dto.UpdateOutcomeValueConfigRequest;
import com.aiagent.platform.approval.ApprovalRequestRepository;
import com.aiagent.platform.approval.ApprovalStatus;
import com.aiagent.platform.approval.ApprovalStatusCountProjection;
import com.aiagent.platform.conversation.ConversationAgentCountProjection;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationChannelCountProjection;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmUsageRecordRepository;
import com.aiagent.platform.llm.UsageCostInputsByProviderModelProjection;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.trace.AgentTrace;
import com.aiagent.platform.trace.AgentTraceRepository;
import com.aiagent.platform.trace.AgentTraceStepRepository;
import com.aiagent.platform.trace.GuardrailReasonProjection;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Read-only aggregation over the EXISTING authoritative tables ({@code outcome_events},
 * {@code conversations}, {@code agent_traces}/{@code agent_trace_steps}, {@code
 * llm_usage_records}, {@code approval_requests}) -- never a second source of truth (see the
 * phase's own architecture principle). Every method here is a plain aggregate read; nothing here
 * changes business behavior or writes anything except {@link #updateValueConfig}, which only ever
 * writes the organization's OWN explicitly-configured business-value numbers, never a computed
 * fact.
 *
 * <p><strong>Timezone (section 17):</strong> this codebase has no organization-level timezone
 * field today (see {@code Organization}'s Javadoc), so this falls back to the SERVER's own
 * default zone ({@link ZoneId#systemDefault()}) -- deliberately matching the zone every other
 * {@code @CreatedDate}-populated {@code LocalDateTime} column in this codebase is already
 * implicitly captured in (e.g. {@code Conversation.createdAt}, {@code AgentTrace.startedAt}),
 * rather than converting to a hardcoded UTC that would silently disagree with them and exclude
 * in-range rows. {@link OutcomeEvent#occurredAt} itself is a pure {@code Instant}, unaffected by
 * this. Not currently configurable per organization -- a documented V1 limitation.
 *
 * <p><strong>Cost estimation (section 12/38):</strong> reuses the EXISTING {@link
 * LlmPricingService} exclusively, grouped by provider/model (a handful of rows, never one row per
 * raw usage record -- see {@link LlmUsageRecordRepository#aggregateCostInputsByProviderModel}).
 * {@code costEstimated} is {@code true} only when pricing was known for EVERY group with nonzero
 * usage in range; otherwise the cost is {@code null} rather than a partial, misleading number.
 */
@Service
public class OutcomeAnalyticsService {

    private static final String PERMISSION_ANALYTICS_VIEW = "ANALYTICS_VIEW";
    private static final String PERMISSION_ORGANIZATION_MANAGE = "ORGANIZATION_MANAGE";

    private final OutcomeEventRepository outcomeEventRepository;
    private final ConversationRepository conversationRepository;
    private final AgentTraceRepository agentTraceRepository;
    private final AgentTraceStepRepository agentTraceStepRepository;
    private final ApprovalRequestRepository approvalRequestRepository;
    private final LlmUsageRecordRepository llmUsageRecordRepository;
    private final LlmPricingService pricingService;
    private final OrganizationOutcomeValueConfigRepository valueConfigRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final TransactionTemplate transactionTemplate;
    private final int defaultRangeDays;

    public OutcomeAnalyticsService(
            OutcomeEventRepository outcomeEventRepository,
            ConversationRepository conversationRepository,
            AgentTraceRepository agentTraceRepository,
            AgentTraceStepRepository agentTraceStepRepository,
            ApprovalRequestRepository approvalRequestRepository,
            LlmUsageRecordRepository llmUsageRecordRepository,
            LlmPricingService pricingService,
            OrganizationOutcomeValueConfigRepository valueConfigRepository,
            OrganizationMembershipService organizationMembershipService,
            PlatformTransactionManager transactionManager,
            @Value("${app.analytics.default-range-days:30}") int defaultRangeDays) {
        this.outcomeEventRepository = outcomeEventRepository;
        this.conversationRepository = conversationRepository;
        this.agentTraceRepository = agentTraceRepository;
        this.agentTraceStepRepository = agentTraceStepRepository;
        this.approvalRequestRepository = approvalRequestRepository;
        this.llmUsageRecordRepository = llmUsageRecordRepository;
        this.pricingService = pricingService;
        this.valueConfigRepository = valueConfigRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.defaultRangeDays = defaultRangeDays;
    }

    private record Range(Instant from, Instant to, LocalDateTime fromLocal, LocalDateTime toLocal) {
    }

    /**
     * {@code Conversation}/{@code AgentTrace}/{@code ApprovalRequest}'s own {@code createdAt}/
     * {@code startedAt} columns are populated by Spring Data's {@code @CreatedDate} using {@code
     * LocalDateTime.now()} -- the JVM's own default zone, NOT UTC (a pre-existing convention
     * across this entire codebase, unrelated to this phase). Converting this service's {@code
     * Instant}-based range into {@code LocalDateTime} MUST use that same zone, or every query
     * against those tables would silently miss rows -- see the phase's own "consistent timezone
     * policy" requirement (section 17): the fallback here is deliberately the server's own zone
     * (matching how every existing timestamp in this codebase is already implicitly interpreted),
     * not a hardcoded UTC assumption that would not match reality. {@link OutcomeEvent#occurredAt}
     * itself stays a pure {@code Instant} throughout, unaffected by this at all.
     */
    private Range resolveRange(Instant from, Instant to) {
        Instant resolvedTo = to != null ? to : Instant.now();
        Instant resolvedFrom = from != null ? from : resolvedTo.minus(java.time.Duration.ofDays(defaultRangeDays));
        ZoneId serverZone = ZoneId.systemDefault();
        return new Range(
                resolvedFrom, resolvedTo, LocalDateTime.ofInstant(resolvedFrom, serverZone), LocalDateTime.ofInstant(resolvedTo, serverZone));
    }

    @Transactional(readOnly = true)
    public OutcomeSummaryResponse getSummary(UUID organizationId, Long userId, UUID agentId, ConversationChannel channel, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);

        long totalConversations = conversationRepository.countFiltered(organizationId, agentId, channel, range.fromLocal(), range.toLocal());
        Map<OutcomeType, Long> counts = outcomeCounts(organizationId, agentId, channel, range);
        long leadsCreated = counts.getOrDefault(OutcomeType.LEAD_CREATED, 0L);
        long qualifiedLeads = counts.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L);
        long appointmentsBooked = counts.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L);
        long appointmentsCompleted = counts.getOrDefault(OutcomeType.APPOINTMENT_COMPLETED, 0L);
        long appointmentsCanceled = counts.getOrDefault(OutcomeType.APPOINTMENT_CANCELED, 0L);
        long humanHandoffs = counts.getOrDefault(OutcomeType.HUMAN_HANDOFF, 0L);
        long callsCompleted = counts.getOrDefault(OutcomeType.CALL_COMPLETED, 0L);
        long emailsSent = counts.getOrDefault(OutcomeType.EMAIL_SENT, 0L);
        long crmSynced = counts.getOrDefault(OutcomeType.CRM_SYNCED, 0L);
        long uniqueCustomers = outcomeEventRepository.countDistinctSourceByOutcomeType(
                organizationId, OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS, range.from(), range.to());

        Double leadConversionRate = leadsCreated > 0 ? (double) qualifiedLeads / leadsCreated : null;
        Double appointmentConversionRate = totalConversations > 0 ? (double) appointmentsBooked / totalConversations : null;
        Double aiHandledPercentage = totalConversations > 0 ? (double) (totalConversations - humanHandoffs) / totalConversations * 100.0 : null;
        Double averageResponseLatencyMs = agentTraceRepository.averageDurationMs(organizationId, agentId, channel, range.fromLocal(), range.toLocal());

        CostResult cost = computeCost(organizationId, agentId, range);
        BigDecimal costPerQualifiedLead = perOutcomeCost(cost.amount(), qualifiedLeads);
        BigDecimal costPerAppointment = perOutcomeCost(cost.amount(), appointmentsBooked);

        EstimatedValueResult estimatedValue = computeEstimatedValue(organizationId, leadsCreated, appointmentsBooked, appointmentsCompleted);

        return new OutcomeSummaryResponse(
                range.from(), range.to(), totalConversations, uniqueCustomers, leadsCreated, qualifiedLeads, appointmentsBooked,
                appointmentsCompleted, appointmentsCanceled, humanHandoffs, callsCompleted, emailsSent, crmSynced, leadConversionRate,
                appointmentConversionRate, aiHandledPercentage, averageResponseLatencyMs, cost.amount(), cost.estimated(), costPerQualifiedLead,
                costPerAppointment, estimatedValue.amount(), estimatedValue.label(), estimatedValue.currency());
    }

    @Transactional(readOnly = true)
    public FunnelResponse getFunnel(UUID organizationId, Long userId, UUID agentId, ConversationChannel channel, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);
        long totalConversations = conversationRepository.countFiltered(organizationId, agentId, channel, range.fromLocal(), range.toLocal());
        Map<OutcomeType, Long> counts = outcomeCounts(organizationId, agentId, channel, range);
        return new FunnelResponse(
                totalConversations, counts.getOrDefault(OutcomeType.LEAD_CREATED, 0L), counts.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L),
                counts.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L), counts.getOrDefault(OutcomeType.APPOINTMENT_COMPLETED, 0L));
    }

    @Transactional(readOnly = true)
    public List<ChannelBreakdownResponse> getChannelBreakdown(UUID organizationId, Long userId, UUID agentId, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);

        Map<ConversationChannel, Long> conversationsByChannel = new EnumMap<>(ConversationChannel.class);
        for (ConversationChannelCountProjection row : conversationRepository.countByChannel(organizationId, agentId, range.fromLocal(), range.toLocal())) {
            conversationsByChannel.put(row.getChannel(), row.getCount());
        }

        Map<ConversationChannel, Map<OutcomeType, Long>> byChannel = new EnumMap<>(ConversationChannel.class);
        Map<OutcomeType, Long> unknownChannel = new EnumMap<>(OutcomeType.class);
        for (com.aiagent.platform.analytics.OutcomeByChannelProjection row :
                outcomeEventRepository.countByOutcomeTypeAndChannel(organizationId, agentId, OutcomeStatus.SUCCESS, range.from(), range.to())) {
            if (row.getChannel() == null) {
                unknownChannel.merge(row.getOutcomeType(), row.getCount(), Long::sum);
            } else {
                byChannel.computeIfAbsent(row.getChannel(), c -> new EnumMap<>(OutcomeType.class)).merge(row.getOutcomeType(), row.getCount(), Long::sum);
            }
        }

        java.util.List<ChannelBreakdownResponse> result = new java.util.ArrayList<>();
        for (ConversationChannel channel : ConversationChannel.values()) {
            long conversations = conversationsByChannel.getOrDefault(channel, 0L);
            Map<OutcomeType, Long> outcomes = byChannel.getOrDefault(channel, Map.of());
            if (conversations == 0 && outcomes.isEmpty()) {
                continue;
            }
            result.add(new ChannelBreakdownResponse(
                    channel.name(), conversations, outcomes.getOrDefault(OutcomeType.LEAD_CREATED, 0L),
                    outcomes.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L), outcomes.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L),
                    outcomes.getOrDefault(OutcomeType.HUMAN_HANDOFF, 0L), outcomes.getOrDefault(OutcomeType.CALL_COMPLETED, 0L)));
        }
        if (!unknownChannel.isEmpty()) {
            result.add(new ChannelBreakdownResponse(
                    "UNKNOWN", 0, unknownChannel.getOrDefault(OutcomeType.LEAD_CREATED, 0L), unknownChannel.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L),
                    unknownChannel.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L), unknownChannel.getOrDefault(OutcomeType.HUMAN_HANDOFF, 0L),
                    unknownChannel.getOrDefault(OutcomeType.CALL_COMPLETED, 0L)));
        }
        return result;
    }

    /**
     * One additional small cost query per agent shown (bounded by an organization's own agent
     * count, never by raw event volume) -- distinct from the "never load raw rows" N+1 concern
     * this codebase otherwise guards against (see {@link LlmUsageRecordRepository#aggregateCostInputsByProviderModel}'s
     * own Javadoc). Agents with zero conversations in range are omitted entirely -- comparing an
     * inactive agent against active ones is not meaningful (section 15).
     */
    @Transactional(readOnly = true)
    public List<AgentBreakdownResponse> getAgentBreakdown(UUID organizationId, Long userId, ConversationChannel channel, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);

        Map<UUID, Long> conversationsByAgent = new java.util.HashMap<>();
        for (ConversationAgentCountProjection row : conversationRepository.countByAgent(organizationId, channel, range.fromLocal(), range.toLocal())) {
            conversationsByAgent.put(row.getAgentId(), row.getCount());
        }
        Map<UUID, Map<OutcomeType, Long>> byAgent = new java.util.HashMap<>();
        for (OutcomeByAgentProjection row : outcomeEventRepository.countByOutcomeTypeAndAgent(organizationId, channel, OutcomeStatus.SUCCESS, range.from(), range.to())) {
            byAgent.computeIfAbsent(row.getAgentId(), a -> new EnumMap<>(OutcomeType.class)).merge(row.getOutcomeType(), row.getCount(), Long::sum);
        }

        return conversationsByAgent.entrySet().stream()
                .map(entry -> {
                    UUID agentId = entry.getKey();
                    long conversations = entry.getValue();
                    Map<OutcomeType, Long> outcomes = byAgent.getOrDefault(agentId, Map.of());
                    long humanHandoffs = outcomes.getOrDefault(OutcomeType.HUMAN_HANDOFF, 0L);
                    Double aiHandledPercentage = conversations > 0 ? (double) (conversations - humanHandoffs) / conversations * 100.0 : null;
                    CostResult cost = computeCost(organizationId, agentId, range);
                    return new AgentBreakdownResponse(
                            agentId, conversations, outcomes.getOrDefault(OutcomeType.LEAD_CREATED, 0L),
                            outcomes.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L), outcomes.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L),
                            humanHandoffs, aiHandledPercentage, cost.amount(), cost.estimated());
                })
                .sorted(Comparator.comparingLong(AgentBreakdownResponse::conversations).reversed())
                .toList();
    }

    @Transactional(readOnly = true)
    public CostAnalyticsResponse getCost(UUID organizationId, Long userId, UUID agentId, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);
        Map<OutcomeType, Long> counts = outcomeCounts(organizationId, agentId, null, range);
        long qualifiedLeads = counts.getOrDefault(OutcomeType.LEAD_QUALIFIED, 0L);
        long appointmentsBooked = counts.getOrDefault(OutcomeType.APPOINTMENT_BOOKED, 0L);
        CostResult cost = computeCost(organizationId, agentId, range);
        return new CostAnalyticsResponse(
                cost.amount(), cost.estimated(), qualifiedLeads, appointmentsBooked, perOutcomeCost(cost.amount(), qualifiedLeads),
                perOutcomeCost(cost.amount(), appointmentsBooked));
    }

    @Transactional(readOnly = true)
    public PolicyInteractionResponse getPolicyInteractions(UUID organizationId, Long userId, UUID agentId, Instant from, Instant to) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);

        Map<ApprovalStatus, Long> approvalCounts = new EnumMap<>(ApprovalStatus.class);
        for (ApprovalStatusCountProjection row : approvalRequestRepository.countByStatusInRange(organizationId, agentId, range.fromLocal(), range.toLocal())) {
            approvalCounts.put(row.getStatus(), row.getCount());
        }

        long blocked = 0;
        long allowed = 0;
        List<PolicyInteractionResponse.GuardrailReasonBreakdown> reasons = new java.util.ArrayList<>();
        for (GuardrailReasonProjection row : agentTraceStepRepository.countGuardrailStepsByReason(organizationId, agentId, range.fromLocal(), range.toLocal())) {
            if (row.isSuccess()) {
                allowed += row.getCount();
            } else {
                blocked += row.getCount();
                reasons.add(new PolicyInteractionResponse.GuardrailReasonBreakdown(row.getReason(), row.getCount()));
            }
        }
        reasons.sort(Comparator.comparingLong(PolicyInteractionResponse.GuardrailReasonBreakdown::count).reversed());

        return new PolicyInteractionResponse(
                approvalCounts.getOrDefault(ApprovalStatus.PENDING, 0L), approvalCounts.getOrDefault(ApprovalStatus.APPROVED, 0L),
                approvalCounts.getOrDefault(ApprovalStatus.REJECTED, 0L), approvalCounts.getOrDefault(ApprovalStatus.EXPIRED, 0L),
                approvalCounts.getOrDefault(ApprovalStatus.EXECUTED, 0L), approvalCounts.getOrDefault(ApprovalStatus.FAILED, 0L),
                blocked, allowed, reasons);
    }

    @Transactional(readOnly = true)
    public Page<OutcomeEventResponse> searchOutcomeEvents(
            UUID organizationId, Long userId, UUID agentId, ConversationChannel channel, OutcomeType outcomeType, OutcomeStatus outcomeStatus,
            Instant from, Instant to, Pageable pageable) {
        requireView(organizationId, userId);
        Range range = resolveRange(from, to);
        Page<OutcomeEvent> page = outcomeEventRepository.search(
                organizationId, agentId, channel, outcomeType, outcomeStatus, range.from(), range.to(), pageable);
        return page.map(this::toEventResponse);
    }

    @Transactional(readOnly = true)
    public OutcomeValueConfigResponse getValueConfig(UUID organizationId, Long userId) {
        requireView(organizationId, userId);
        return valueConfigRepository.findByOrganizationId(organizationId)
                .map(this::toValueConfigResponse)
                .orElse(new OutcomeValueConfigResponse("USD", null, null, null));
    }

    public OutcomeValueConfigResponse updateValueConfig(UUID organizationId, Long userId, UpdateOutcomeValueConfigRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ORGANIZATION_MANAGE);
        OrganizationOutcomeValueConfig saved = transactionTemplate.execute(status -> {
            OrganizationOutcomeValueConfig config = valueConfigRepository.findByOrganizationId(organizationId)
                    .orElseGet(() -> {
                        OrganizationOutcomeValueConfig created = new OrganizationOutcomeValueConfig();
                        created.setOrganizationId(organizationId);
                        return created;
                    });
            config.setCurrency(request.currency());
            config.setEstimatedValuePerLead(request.estimatedValuePerLead());
            config.setEstimatedValuePerAppointment(request.estimatedValuePerAppointment());
            config.setEstimatedValuePerConversion(request.estimatedValuePerConversion());
            return valueConfigRepository.save(config);
        });
        return toValueConfigResponse(saved);
    }

    private void requireView(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_ANALYTICS_VIEW);
    }

    private Map<OutcomeType, Long> outcomeCounts(UUID organizationId, UUID agentId, ConversationChannel channel, Range range) {
        Map<OutcomeType, Long> counts = new EnumMap<>(OutcomeType.class);
        for (OutcomeCountProjection row :
                outcomeEventRepository.countByOutcomeType(organizationId, agentId, channel, OutcomeStatus.SUCCESS, range.from(), range.to())) {
            counts.put(row.getOutcomeType(), row.getCount());
        }
        return counts;
    }

    private record CostResult(BigDecimal amount, boolean estimated) {
    }

    private CostResult computeCost(UUID organizationId, UUID agentId, Range range) {
        List<UsageCostInputsByProviderModelProjection> rows =
                llmUsageRecordRepository.aggregateCostInputsByProviderModel(organizationId, range.fromLocal(), range.toLocal(), agentId);
        if (rows.isEmpty()) {
            return new CostResult(null, false);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (UsageCostInputsByProviderModelProjection row : rows) {
            if (row.getSumInputTokens() == 0 && row.getSumOutputTokens() == 0) {
                continue;
            }
            Optional<BigDecimal> cost = pricingService.estimateCostUsd(
                    row.getProvider(), row.getModel(), (int) Math.min(row.getSumInputTokens(), Integer.MAX_VALUE),
                    (int) Math.min(row.getSumOutputTokens(), Integer.MAX_VALUE));
            if (cost.isEmpty()) {
                return new CostResult(null, false);
            }
            total = total.add(cost.get());
        }
        return new CostResult(total, true);
    }

    private BigDecimal perOutcomeCost(BigDecimal cost, long count) {
        if (cost == null || count <= 0) {
            return null;
        }
        return cost.divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
    }

    private record EstimatedValueResult(BigDecimal amount, String label, String currency) {
    }

    private EstimatedValueResult computeEstimatedValue(UUID organizationId, long leadsCreated, long appointmentsBooked, long appointmentsCompleted) {
        Optional<OrganizationOutcomeValueConfig> maybeConfig = valueConfigRepository.findByOrganizationId(organizationId);
        if (maybeConfig.isEmpty()) {
            return new EstimatedValueResult(null, null, "USD");
        }
        OrganizationOutcomeValueConfig config = maybeConfig.get();
        boolean anyConfigured = config.getEstimatedValuePerLead() != null || config.getEstimatedValuePerAppointment() != null
                || config.getEstimatedValuePerConversion() != null;
        if (!anyConfigured) {
            return new EstimatedValueResult(null, null, config.getCurrency());
        }
        BigDecimal total = BigDecimal.ZERO;
        if (config.getEstimatedValuePerLead() != null) {
            total = total.add(config.getEstimatedValuePerLead().multiply(BigDecimal.valueOf(leadsCreated)));
        }
        if (config.getEstimatedValuePerAppointment() != null) {
            total = total.add(config.getEstimatedValuePerAppointment().multiply(BigDecimal.valueOf(appointmentsBooked)));
        }
        // Applied to COMPLETED appointments, not a "lead converted" event -- this catalog has no
        // dedicated conversion outcome type (see OutcomeType's Javadoc); a completed appointment
        // is the closest genuinely trusted transition to "a conversion" that V1 tracks.
        if (config.getEstimatedValuePerConversion() != null) {
            total = total.add(config.getEstimatedValuePerConversion().multiply(BigDecimal.valueOf(appointmentsCompleted)));
        }
        return new EstimatedValueResult(total, "Estimated value influenced", config.getCurrency());
    }

    private OutcomeEventResponse toEventResponse(OutcomeEvent event) {
        UUID traceId = resolveBestEffortTraceId(event);
        return new OutcomeEventResponse(
                event.getId(), event.getAgentId(), event.getConversationId(), event.getChannel() != null ? event.getChannel().name() : null,
                event.getOutcomeType().name(), event.getOutcomeStatus().name(), event.getSourceType().name(), event.getSourceId(),
                event.getOccurredAt(), traceId);
    }

    /** Best-effort only (section 20) -- the most recent trace for the same conversation at or before the event's own timestamp; {@code null} if the conversation has no trace, or the event carries no conversationId at all. */
    private UUID resolveBestEffortTraceId(OutcomeEvent event) {
        if (event.getConversationId() == null) {
            return null;
        }
        // Same system-zone conversion as resolveRange() -- AgentTrace.startedAt is a @CreatedDate-style column too.
        LocalDateTime occurredAtLocal = LocalDateTime.ofInstant(event.getOccurredAt(), ZoneId.systemDefault());
        return agentTraceRepository.findByOrganizationIdAndConversationIdOrderByStartedAtDesc(event.getOrganizationId(), event.getConversationId())
                .stream()
                .filter(trace -> !trace.getStartedAt().isAfter(occurredAtLocal))
                .map(AgentTrace::getId)
                .findFirst()
                .orElse(null);
    }

    private OutcomeValueConfigResponse toValueConfigResponse(OrganizationOutcomeValueConfig config) {
        return new OutcomeValueConfigResponse(
                config.getCurrency(), config.getEstimatedValuePerLead(), config.getEstimatedValuePerAppointment(),
                config.getEstimatedValuePerConversion());
    }
}
