package com.aiagent.platform.journey;

import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The entire journey "job platform" -- a lightweight {@code @Scheduled} poller reading due {@link
 * JourneyExecution} rows straight from Postgres, mirroring {@code OutboundCallScheduler}'s
 * identical "no Quartz, no separate job queue service" pattern, but with a genuinely atomic claim
 * (see {@link JourneyExecutionRepository#claimDue}) for real multi-instance safety (section 31) --
 * {@code OutboundCallScheduler}'s own optimistic-locking-only approach was deliberately NOT
 * copied here, since this phase's spec explicitly requires database-safe atomic claiming.
 *
 * <p>Always registered ({@code @EnableScheduling} is already set on the main application class --
 * see {@code TraceRetentionService}/{@code OutboundCallScheduler}), and a genuine no-op whenever
 * there are no due executions, which is the default in every test context (nothing creates a
 * journey execution unless a test explicitly does).
 *
 * <p><strong>Stuck-{@code PROCESSING}-row recovery (section 47):</strong> {@link
 * #recoverStuckExecutions()} runs on the SAME bean/poller (never a second scheduler) and sweeps
 * any row that has sat in {@code PROCESSING} longer than {@code
 * app.journey.processing-timeout-minutes} -- almost certainly a worker that crashed between
 * {@link JourneyExecutionRepository#claimDue} and persisting its next state. It is marked {@code
 * FAILED} with {@code endedReason = "PROCESSING_TIMEOUT_MANUAL_REVIEW"} and left there for a human
 * to look at -- deliberately NEVER auto-retried, since whether the crashed worker's outbound
 * action (a WhatsApp send, a call) actually went out or not is genuinely unknown, and blindly
 * retrying risks a double-send (the phase's own explicit "prefer UNKNOWN/MANUAL_REVIEW over a
 * blind retry of an ambiguous side effect" requirement).
 */
@Component
public class JourneyScheduler {

    private static final Logger log = LoggerFactory.getLogger(JourneyScheduler.class);

    private final JourneyExecutionRepository executionRepository;
    private final JourneyExecutionRunner executionRunner;
    private final int batchSize;
    private final int processingTimeoutMinutes;

    public JourneyScheduler(
            JourneyExecutionRepository executionRepository,
            JourneyExecutionRunner executionRunner,
            @Value("${app.journey.scheduler.batch-size:50}") int batchSize,
            @Value("${app.journey.processing-timeout-minutes:30}") int processingTimeoutMinutes) {
        this.executionRepository = executionRepository;
        this.executionRunner = executionRunner;
        this.batchSize = batchSize;
        this.processingTimeoutMinutes = processingTimeoutMinutes;
    }

    @Scheduled(fixedDelayString = "${app.journey.scheduler.poll-interval-seconds:30}000")
    public void pollAndProcessDueExecutions() {
        LocalDateTime now = LocalDateTime.now();
        Pageable page = PageRequest.of(0, batchSize);
        List<JourneyExecution> due = executionRepository.findByStatusAndNextRunAtLessThanEqualAndIsEvaluationFalseOrderByNextRunAtAsc(
                JourneyExecutionStatus.PENDING, now, page);
        for (JourneyExecution execution : due) {
            try {
                int claimed = executionRepository.claimDue(execution.getId(), LocalDateTime.now());
                if (claimed == 0) {
                    continue;
                }
                executionRunner.process(execution.getId());
            } catch (RuntimeException ex) {
                log.error("Unexpected failure processing journey execution executionId={}", execution.getId(), ex);
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.journey.scheduler.poll-interval-seconds:30}000")
    public void recoverStuckExecutions() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(processingTimeoutMinutes);
        List<JourneyExecution> stuck = executionRepository.findByStatusAndProcessingStartedAtLessThan(JourneyExecutionStatus.PROCESSING, cutoff);
        for (JourneyExecution execution : stuck) {
            try {
                execution.setStatus(JourneyExecutionStatus.FAILED);
                execution.setEndedReason("PROCESSING_TIMEOUT_MANUAL_REVIEW");
                execution.setNextRunAt(null);
                executionRepository.save(execution);
                log.warn("Recovered stuck journey execution executionId={} processingStartedAt={}", execution.getId(), execution.getProcessingStartedAt());
            } catch (RuntimeException ex) {
                log.error("Failed to recover stuck journey execution executionId={}", execution.getId(), ex);
            }
        }
    }
}
