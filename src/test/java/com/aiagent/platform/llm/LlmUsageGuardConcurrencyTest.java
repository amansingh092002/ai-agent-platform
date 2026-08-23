package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Production Hardening Phase 2, item 6: a real concurrency regression test for the quota
 * check-then-record race fixed in {@link LlmUsageGuard}. Deliberately NOT {@code @Transactional}
 * -- concurrent requests need their own genuinely separate database transactions/connections for
 * the {@code SELECT ... FOR UPDATE} row lock to actually serialize them; a single wrapping test
 * transaction would make every "concurrent" call join the same transaction and prove nothing.
 * Cleans up manually in {@link #tearDown()} instead.
 */
@SpringBootTest
class LlmUsageGuardConcurrencyTest {

    @Autowired
    private LlmUsageGuard llmUsageGuard;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private OrganizationLlmQuotaRepository quotaRepository;

    @Autowired
    private LlmUsageRecordRepository usageRecordRepository;

    @MockitoBean
    private AnthropicLlmProvider anthropicLlmProvider;

    private Organization organization;
    private Agent agent;

    @BeforeEach
    void setUp() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
        when(anthropicLlmProvider.complete(any()))
                .thenReturn(new LlmCompletionResponse("Hello!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of()));

        organization = new Organization();
        organization.setName("Concurrency Org " + UUID.randomUUID());
        organization.setSlug("concurrency-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organization = organizationRepository.saveAndFlush(organization);

        agent = new Agent();
        agent.setOrganizationId(organization.getId());
        agent.setName("Concurrency Agent");
        agent.setDescription("test agent");
        agent.setSystemPrompt("You are a test agent.");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setMaxTokens(1024);
        agent.setStatus(AgentStatus.ACTIVE);
        agent = agentRepository.saveAndFlush(agent);

        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organization.getId());
        quota.setMonthlyTokenLimit(1_000_000L);
        // The requirement under test: with a monthly REQUEST limit of exactly 1, N concurrent
        // requests for the same organization must let exactly 1 through, not N.
        quota.setMonthlyRequestLimit(1);
        quota.setDailyRequestLimit(null);
        quota.setEnabled(true);
        quotaRepository.saveAndFlush(quota);
    }

    @AfterEach
    void tearDown() {
        usageRecordRepository.findByOrganizationId(organization.getId()).forEach(usageRecordRepository::delete);
        organizationRepository.findById(organization.getId()).ifPresent(organizationRepository::delete);
    }

    @Test
    void onlyOneOfManyConcurrentRequestsSucceedsWhenMonthlyRequestLimitIsOne() throws Exception {
        int concurrentRequests = 8;
        ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
        CountDownLatch startLatch = new CountDownLatch(1);

        try {
            List<Callable<Boolean>> tasks = IntStream.range(0, concurrentRequests)
                    .<Callable<Boolean>>mapToObj(i -> () -> {
                        startLatch.await();
                        try {
                            llmUsageGuard.executeCompletion(
                                    organization.getId(), agent.getId(), List.of(new LlmMessage(LlmMessageRole.USER, "hi")));
                            return true;
                        } catch (LlmQuotaExceededException ex) {
                            return false;
                        }
                    })
                    .collect(Collectors.toList());

            List<Future<Boolean>> futures = tasks.stream().map(executor::submit).collect(Collectors.toList());
            startLatch.countDown();

            long succeeded = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(30, TimeUnit.SECONDS)) {
                    succeeded++;
                }
            }

            // The whole point of the fix: exactly the configured limit (1) gets through,
            // regardless of how many concurrent requests raced for it.
            assertThat(succeeded).isEqualTo(1);
            verify(anthropicLlmProvider, times(1)).complete(any());

            List<LlmUsageRecord> records = usageRecordRepository.findByOrganizationId(organization.getId());
            assertThat(records).hasSize(1);
            assertThat(records.get(0).getStatus()).isEqualTo(UsageRequestStatus.SUCCESS);
        } finally {
            executor.shutdownNow();
        }
    }
}
