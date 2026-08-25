package com.aiagent.platform.evaluation;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.dto.ChatState;
import com.aiagent.platform.trace.AgentTrace;
import com.aiagent.platform.trace.AgentTraceRepository;
import com.aiagent.platform.trace.AgentTraceStep;
import com.aiagent.platform.trace.AgentTraceStepRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executes every enabled {@link EvaluationCase} in a dataset through the REAL, unmodified {@link
 * ChatService#sendMessage} pipeline -- memory, RAG, tools, policies, the LLM, quota, and rate
 * limits are all genuinely exercised, never a second, lighter-weight execution path (see the
 * phase's own "an evaluation that bypasses the real runtime is not useful" requirement). The
 * ONLY difference from a real customer message is {@code dryRun=true}, which routes tool calls
 * with genuine external side effects through their simulated branch (see {@code
 * ToolExecutionContext}'s Javadoc) -- this is what makes it safe to run automatically and
 * repeatedly with no real bookings/emails/CRM writes.
 *
 * <p>Each case gets its own fresh conversation (never threaded together) and produces its own
 * {@link AgentTrace} via {@link ChatService}'s existing tracing (see {@code TraceRecorder}) --
 * {@link EvaluationResult#getTraceId()} links directly to it, so a failed case can be inspected
 * exactly like a real production trace.
 *
 * <p>Runs entirely OUTSIDE any single long transaction (each case may involve several real LLM
 * round-trips) -- only the short create/update/finalize writes around each case are transactional,
 * matching {@code ChatService}/{@code ApprovalService}'s established convention.
 */
@Service
public class EvaluationRunner {

    private static final Logger log = LoggerFactory.getLogger(EvaluationRunner.class);

    private final ChatService chatService;
    private final EvaluationCaseRepository caseRepository;
    private final EvaluationRunRepository runRepository;
    private final EvaluationResultRepository resultRepository;
    private final AgentTraceRepository traceRepository;
    private final AgentTraceStepRepository traceStepRepository;
    private final EvaluationScorer scorer;
    private final TransactionTemplate transactionTemplate;

    public EvaluationRunner(
            ChatService chatService,
            EvaluationCaseRepository caseRepository,
            EvaluationRunRepository runRepository,
            EvaluationResultRepository resultRepository,
            AgentTraceRepository traceRepository,
            AgentTraceStepRepository traceStepRepository,
            EvaluationScorer scorer,
            PlatformTransactionManager transactionManager) {
        this.chatService = chatService;
        this.caseRepository = caseRepository;
        this.runRepository = runRepository;
        this.resultRepository = resultRepository;
        this.traceRepository = traceRepository;
        this.traceStepRepository = traceStepRepository;
        this.scorer = scorer;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** {@code dataset} is assumed already tenant-resolved by the caller (see {@code EvaluationService}). Returns the completed run's id. */
    public UUID run(EvaluationDataset dataset) {
        List<EvaluationCase> cases = caseRepository.findByDatasetIdAndEnabledTrueOrderByCreatedAtAsc(dataset.getId());

        UUID runId = transactionTemplate.execute(status -> {
            EvaluationRun run = new EvaluationRun();
            run.setOrganizationId(dataset.getOrganizationId());
            run.setDatasetId(dataset.getId());
            run.setAgentId(dataset.getAgentId());
            run.setStatus(EvaluationRunStatus.RUNNING);
            run.setStartedAt(LocalDateTime.now());
            run.setCreatedAt(LocalDateTime.now());
            run.setTotalCases(cases.size());
            return runRepository.save(run).getId();
        });

        int passed = 0;
        int failed = 0;
        int errored = 0;
        for (EvaluationCase evalCase : cases) {
            EvaluationResultStatus outcome = executeCase(runId, dataset.getAgentId(), evalCase);
            switch (outcome) {
                case PASS -> passed++;
                case FAIL -> failed++;
                case ERROR -> errored++;
            }
        }

        int finalPassed = passed;
        int finalFailed = failed;
        int finalErrored = errored;
        transactionTemplate.executeWithoutResult(status -> {
            EvaluationRun run = runRepository.findById(runId).orElseThrow();
            run.setStatus(EvaluationRunStatus.COMPLETED);
            run.setCompletedAt(LocalDateTime.now());
            run.setPassed(finalPassed);
            run.setFailed(finalFailed);
            run.setErrored(finalErrored);
            runRepository.save(run);
        });
        return runId;
    }

    private EvaluationResultStatus executeCase(UUID runId, UUID agentId, EvaluationCase evalCase) {
        long startNanos = System.nanoTime();
        try {
            ChatService.ChatResult result = chatService.sendMessage(agentId, null, evalCase.getInput(), true);
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;

            AgentTrace trace = result.traceId() == null ? null : traceRepository.findById(result.traceId()).orElse(null);
            List<AgentTraceStep> steps = trace == null ? List.of() : traceStepRepository.findByTraceIdOrderBySequenceNumberAsc(trace.getId());
            String finalText = result.state() == ChatState.COMPLETED && result.assistantMessage() != null
                    ? result.assistantMessage().getContent() : null;
            boolean pendingApproval = result.state() == ChatState.APPROVAL_REQUIRED;

            EvaluationScorer.ScoreOutcome scored = scorer.score(evalCase, finalText, pendingApproval, steps, latencyMs, trace);
            saveResult(runId, evalCase.getId(), result.traceId(), scored.status(), scored.score(), latencyMs, trace,
                    String.join("; ", scored.failureReasons()), writeFailureReasons(scored.failureReasons()));
            return scored.status();
        } catch (RuntimeException ex) {
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("Evaluation case execution failed runId={} caseId={}", runId, evalCase.getId(), ex);
            saveResult(runId, evalCase.getId(), null, EvaluationResultStatus.ERROR, null, latencyMs, null,
                    ex.getClass().getSimpleName(), null);
            return EvaluationResultStatus.ERROR;
        }
    }

    private String writeFailureReasons(List<String> reasons) {
        return reasons.isEmpty() ? null : String.join("\n", reasons);
    }

    private void saveResult(
            UUID runId, UUID caseId, UUID traceId, EvaluationResultStatus status, java.math.BigDecimal score, long latencyMs,
            AgentTrace trace, String failureReason, String evaluatorResultJson) {
        transactionTemplate.executeWithoutResult(status2 -> {
            EvaluationResult result = new EvaluationResult();
            result.setRunId(runId);
            result.setCaseId(caseId);
            result.setTraceId(traceId);
            result.setStatus(status);
            result.setScore(score);
            result.setLatencyMs(latencyMs);
            result.setTotalTokens(trace == null ? null : trace.getTotalTokens());
            result.setEstimatedCostUsd(trace == null ? null : trace.getEstimatedCostUsd());
            result.setFailureReason(failureReason != null && failureReason.length() > 1000 ? failureReason.substring(0, 1000) : failureReason);
            result.setEvaluatorResultJson(evaluatorResultJson);
            result.setCreatedAt(LocalDateTime.now());
            resultRepository.save(result);
        });
    }
}
