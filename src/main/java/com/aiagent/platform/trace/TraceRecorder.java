package com.aiagent.platform.trace;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.llm.LlmPricingService;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.tool.TraceStepRecord;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The ONLY place {@link AgentTrace}/{@link AgentTraceStep} rows are written -- injected into
 * exactly three classes ({@code ChatService}, {@code ApprovalService}, {@code
 * RealtimeVoiceOrchestrator}), each of which observes its own existing pipeline and reports what
 * happened here; none of them, nor {@code AgentRuntime}/{@code ToolCallResolver} underneath them,
 * changes any business behavior because tracing exists.
 *
 * <p><strong>Never breaks the customer-facing request (hard requirement):</strong> every public
 * method here is wrapped in its own try/catch around a short {@link TransactionTemplate}
 * transaction -- a persistence failure is logged at WARN and swallowed, never rethrown. Callers
 * pass the possibly-null {@code traceId} a failed {@link #startTrace} produced straight through
 * to later calls; every method here treats a {@code null} id as a silent no-op. This is
 * deliberately NOT {@code @Transactional} on this class's own methods (would not apply to
 * self-invocation, and callers here often need to record steps and finalize as two separate
 * short transactions around a long-running real operation in between -- same reasoning as {@code
 * ChatService}/{@code LlmUsageGuard}).
 *
 * <p><strong>Cost:</strong> {@link #finalizeTrace} derives {@link AgentTrace#getEstimatedCostUsd()}
 * exclusively from the SAME {@link LlmPricingService} every other cost figure in this codebase
 * uses, applied to the {@code LLM_CALL} steps already persisted for this trace -- never a second,
 * duplicate accounting system. If pricing is unknown for every round (true today -- see {@code
 * UnknownLlmPricingService}), the trace's cost stays {@code null} with {@code costEstimated=false}
 * rather than a fabricated number.
 */
@Component
public class TraceRecorder {

    private static final Logger log = LoggerFactory.getLogger(TraceRecorder.class);

    private final AgentTraceRepository traceRepository;
    private final AgentTraceStepRepository stepRepository;
    private final TraceRedactor redactor;
    private final LlmPricingService pricingService;
    private final TransactionTemplate transactionTemplate;

    public TraceRecorder(
            AgentTraceRepository traceRepository,
            AgentTraceStepRepository stepRepository,
            TraceRedactor redactor,
            LlmPricingService pricingService,
            PlatformTransactionManager transactionManager) {
        this.traceRepository = traceRepository;
        this.stepRepository = stepRepository;
        this.redactor = redactor;
        this.pricingService = pricingService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Returns {@code null} (never throws) if the trace could not be created -- every other method here treats that as "tracing unavailable for this request" and no-ops. */
    public UUID startTrace(
            UUID organizationId, UUID agentId, UUID conversationId, ConversationChannel channel,
            AgentTraceExecutionType executionType, String requestId) {
        try {
            return transactionTemplate.execute(status -> {
                AgentTrace trace = new AgentTrace();
                trace.setOrganizationId(organizationId);
                trace.setAgentId(agentId);
                trace.setConversationId(conversationId);
                trace.setChannel(channel);
                trace.setExecutionType(executionType);
                trace.setStatus(AgentTraceStatus.RUNNING);
                trace.setStartedAt(LocalDateTime.now());
                trace.setRequestId(requestId);
                return traceRepository.save(trace).getId();
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to start trace organizationId={} agentId={}", organizationId, agentId, ex);
            return null;
        }
    }

    /** For steps ChatService/ApprovalService/the voice orchestrator observe directly (REQUEST, MEMORY_RETRIEVAL, RAG_RETRIEVAL, APPROVAL, FINAL_RESPONSE, ERROR). */
    public void recordStep(UUID traceId, TraceStepType type, String name, boolean success, long durationMs, String inputSummary, String outputSummary, String errorMessage) {
        if (traceId == null) {
            return;
        }
        try {
            transactionTemplate.executeWithoutResult(status -> {
                AgentTraceStep step = new AgentTraceStep();
                step.setTraceId(traceId);
                step.setStepType(type);
                step.setName(name);
                step.setSuccess(success);
                step.setDurationMs(durationMs);
                step.setInputSummary(redactor.redactAndTruncate(inputSummary));
                step.setOutputSummary(redactor.redactAndTruncate(outputSummary));
                step.setErrorMessage(redactor.redactAndTruncate(errorMessage));
                step.setSequenceNumber(stepRepository.countByTraceId(traceId));
                step.setCreatedAt(LocalDateTime.now());
                stepRepository.save(step);
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to record trace step traceId={} type={}", traceId, type, ex);
        }
    }

    /** Converts {@code AgentRuntime}'s plain-data {@link TraceStepRecord}s (LLM_CALL/TOOL_CALL) into persisted rows, continuing the sequence from whatever is already stored for this trace. */
    public void recordRuntimeSteps(UUID traceId, List<TraceStepRecord> steps) {
        if (traceId == null || steps == null || steps.isEmpty()) {
            return;
        }
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int sequence = stepRepository.countByTraceId(traceId);
                for (TraceStepRecord record : steps) {
                    AgentTraceStep step = new AgentTraceStep();
                    step.setTraceId(traceId);
                    step.setStepType(TraceStepType.valueOf(record.stepType().name()));
                    step.setName(record.name());
                    step.setSuccess(record.success());
                    step.setDurationMs(record.durationMs());
                    step.setInputSummary(redactor.redactAndTruncate(record.inputSummary()));
                    step.setOutputSummary(redactor.redactAndTruncate(record.outputSummary()));
                    step.setInputTokens(record.inputTokens());
                    step.setOutputTokens(record.outputTokens());
                    step.setModel(record.model());
                    step.setProvider(record.provider() == null ? null : record.provider().name());
                    step.setModelTier(record.modelTier());
                    step.setRouteReason(record.routeReason());
                    step.setErrorMessage(redactor.redactAndTruncate(record.errorMessage()));
                    step.setSequenceNumber(sequence++);
                    step.setCreatedAt(LocalDateTime.now());
                    stepRepository.save(step);
                }
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to record runtime trace steps traceId={}", traceId, ex);
        }
    }

    /** Sums token/cost totals from the steps already persisted for this trace and marks it terminal -- see the class Javadoc on why this never throws. */
    public void finalizeTrace(UUID traceId, AgentTraceStatus status, String errorCode, String errorMessageSafe) {
        if (traceId == null) {
            return;
        }
        try {
            transactionTemplate.executeWithoutResult(txStatus -> {
                Optional<AgentTrace> maybeTrace = traceRepository.findById(traceId);
                if (maybeTrace.isEmpty()) {
                    return;
                }
                AgentTrace trace = maybeTrace.get();
                List<AgentTraceStep> steps = stepRepository.findByTraceIdOrderBySequenceNumberAsc(traceId);

                int totalInput = 0;
                int totalOutput = 0;
                BigDecimal totalCost = BigDecimal.ZERO;
                boolean anyCostKnown = false;
                for (AgentTraceStep step : steps) {
                    if (step.getStepType() != TraceStepType.LLM_CALL) {
                        continue;
                    }
                    totalInput += step.getInputTokens() == null ? 0 : step.getInputTokens();
                    totalOutput += step.getOutputTokens() == null ? 0 : step.getOutputTokens();
                    Optional<BigDecimal> cost = estimateStepCost(step);
                    if (cost.isPresent()) {
                        totalCost = totalCost.add(cost.get());
                        anyCostKnown = true;
                    }
                }

                trace.setStatus(status);
                trace.setCompletedAt(LocalDateTime.now());
                trace.setDurationMs(ChronoUnit.MILLIS.between(trace.getStartedAt(), trace.getCompletedAt()));
                trace.setTotalInputTokens(totalInput);
                trace.setTotalOutputTokens(totalOutput);
                trace.setTotalTokens(totalInput + totalOutput);
                trace.setEstimatedCostUsd(anyCostKnown ? totalCost : null);
                trace.setCostEstimated(anyCostKnown);
                trace.setErrorCode(errorCode);
                trace.setErrorMessageSafe(errorMessageSafe == null ? null : redactor.redactAndTruncate(errorMessageSafe));
                traceRepository.save(trace);
            });
        } catch (RuntimeException ex) {
            log.warn("Failed to finalize trace traceId={} status={}", traceId, status, ex);
        }
    }

    private Optional<BigDecimal> estimateStepCost(AgentTraceStep step) {
        if (step.getProvider() == null || step.getModel() == null) {
            return Optional.empty();
        }
        try {
            LlmProviderType provider = LlmProviderType.valueOf(step.getProvider());
            int inputTokens = step.getInputTokens() == null ? 0 : step.getInputTokens();
            int outputTokens = step.getOutputTokens() == null ? 0 : step.getOutputTokens();
            return pricingService.estimateCostUsd(provider, step.getModel(), inputTokens, outputTokens);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
