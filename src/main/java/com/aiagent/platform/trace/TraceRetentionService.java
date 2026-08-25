package com.aiagent.platform.trace;

import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Configurable, Postgres-only trace retention -- {@code app.trace.retention-days} (default 90;
 * {@code <= 0} disables cleanup entirely). Deletes {@link AgentTrace} rows older than the cutoff;
 * {@link AgentTraceStep} rows cascade via the DB foreign key (see the V25 migration), never a
 * second, separately-maintained delete. No new infrastructure -- reuses the {@code
 * @EnableScheduling} already active for {@code OutboundCallScheduler} (Voice phase).
 */
@Component
public class TraceRetentionService {

    private static final Logger log = LoggerFactory.getLogger(TraceRetentionService.class);

    private final AgentTraceRepository traceRepository;
    private final TransactionTemplate transactionTemplate;
    private final int retentionDays;

    public TraceRetentionService(
            AgentTraceRepository traceRepository,
            PlatformTransactionManager transactionManager,
            @Value("${app.trace.retention-days:90}") int retentionDays) {
        this.traceRepository = traceRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "0 30 3 * * *")
    public void deleteExpiredTraces() {
        if (retentionDays <= 0) {
            return;
        }
        try {
            LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
            Integer deleted = transactionTemplate.execute(status -> traceRepository.deleteByCreatedAtBefore(cutoff));
            if (deleted != null && deleted > 0) {
                log.info("Deleted {} traces older than {} days", deleted, retentionDays);
            }
        } catch (RuntimeException ex) {
            log.warn("Trace retention cleanup failed", ex);
        }
    }
}
