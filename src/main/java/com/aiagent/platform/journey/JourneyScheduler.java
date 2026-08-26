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
 */
@Component
public class JourneyScheduler {

    private static final Logger log = LoggerFactory.getLogger(JourneyScheduler.class);

    private final JourneyExecutionRepository executionRepository;
    private final JourneyExecutionRunner executionRunner;
    private final int batchSize;

    public JourneyScheduler(
            JourneyExecutionRepository executionRepository,
            JourneyExecutionRunner executionRunner,
            @Value("${app.journey.scheduler.batch-size:50}") int batchSize) {
        this.executionRepository = executionRepository;
        this.executionRunner = executionRunner;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.journey.scheduler.poll-interval-seconds:30}000")
    public void pollAndProcessDueExecutions() {
        LocalDateTime now = LocalDateTime.now();
        Pageable page = PageRequest.of(0, batchSize);
        List<JourneyExecution> due = executionRepository.findByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc(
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
}
