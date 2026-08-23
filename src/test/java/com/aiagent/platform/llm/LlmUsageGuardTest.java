package com.aiagent.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Spring context, real Postgres (matching this project's established test style), but
 * {@link AnthropicLlmProvider} is replaced with a Mockito mock -- no real, paid provider call
 * is ever made. {@code providerType} must still be stubbed because Mockito mocks a concrete
 * class's methods as no-ops by default, and {@code LlmUsageGuard} builds its provider registry
 * keyed by {@link LlmProvider#getProviderType()}.
 */
@SpringBootTest
@Transactional
class LlmUsageGuardTest {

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

    @BeforeEach
    void stubProviderType() {
        when(anthropicLlmProvider.getProviderType()).thenReturn(LlmProviderType.ANTHROPIC);
    }

    private Organization persistOrganization(String slugPrefix) {
        Organization organization = new Organization();
        organization.setName("Org " + slugPrefix);
        organization.setSlug(slugPrefix + "-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization);
    }

    private Agent persistAgent(UUID organizationId, AgentStatus status) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Test Agent");
        agent.setDescription("test agent");
        agent.setSystemPrompt("You are a test agent.");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setMaxTokens(1024);
        agent.setStatus(status);
        return agentRepository.saveAndFlush(agent);
    }

    private void persistQuota(UUID organizationId, long monthlyTokenLimit, int monthlyRequestLimit, Integer dailyRequestLimit, boolean enabled) {
        OrganizationLlmQuota quota = new OrganizationLlmQuota();
        quota.setOrganizationId(organizationId);
        quota.setMonthlyTokenLimit(monthlyTokenLimit);
        quota.setMonthlyRequestLimit(monthlyRequestLimit);
        quota.setDailyRequestLimit(dailyRequestLimit);
        quota.setEnabled(enabled);
        quotaRepository.saveAndFlush(quota);
    }

    private void persistUsageRecord(UUID organizationId, UUID agentId, int totalTokens, UsageRequestStatus status) {
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(LlmProviderType.ANTHROPIC);
        record.setModel("claude-sonnet-5");
        record.setInputTokens(totalTokens);
        record.setOutputTokens(0);
        record.setTotalTokens(totalTokens);
        record.setStatus(status);
        usageRecordRepository.saveAndFlush(record);
    }

    private LlmCompletionResponse cannedResponse() {
        return new LlmCompletionResponse("Hello!", LlmProviderType.ANTHROPIC, "claude-sonnet-5", 10, 5, 15, Map.of());
    }

    @Test
    void quotaAvailableAllowsProviderCall() {
        Organization organization = persistOrganization("guard-ok");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, true);
        when(anthropicLlmProvider.complete(any())).thenReturn(cannedResponse());

        LlmCompletionResponse response = llmUsageGuard.executeCompletion(
                organization.getId(), agent.getId(), List.of(new LlmMessage(LlmMessageRole.USER, "hi")));

        assertThat(response.text()).isEqualTo("Hello!");
        verify(anthropicLlmProvider).complete(any());
    }

    @Test
    void noQuotaConfiguredRejectsRequestWithoutCallingProvider() {
        Organization organization = persistOrganization("guard-noquota");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class)
                .satisfies(ex -> assertThat(((LlmQuotaExceededException) ex).getReason())
                        .isEqualTo(LlmQuotaExceededReason.NO_QUOTA_CONFIGURED));
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void disabledQuotaRejectsRequestWithoutCallingProvider() {
        Organization organization = persistOrganization("guard-disabled");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, false);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class);
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void monthlyTokenLimitExceededPreventsProviderCall() {
        Organization organization = persistOrganization("guard-monthly-tokens");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 100L, 1000, null, true);
        persistUsageRecord(organization.getId(), agent.getId(), 150, UsageRequestStatus.SUCCESS);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class)
                .satisfies(ex -> assertThat(((LlmQuotaExceededException) ex).getReason())
                        .isEqualTo(LlmQuotaExceededReason.MONTHLY_TOKEN_LIMIT));
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void monthlyRequestQuotaExceededPreventsProviderCall() {
        Organization organization = persistOrganization("guard-monthly-requests");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1, null, true);
        persistUsageRecord(organization.getId(), agent.getId(), 10, UsageRequestStatus.SUCCESS);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class)
                .satisfies(ex -> assertThat(((LlmQuotaExceededException) ex).getReason())
                        .isEqualTo(LlmQuotaExceededReason.MONTHLY_REQUEST_LIMIT));
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void dailyRequestQuotaExceededPreventsProviderCall() {
        Organization organization = persistOrganization("guard-daily-requests");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        // generous monthly limit, tight daily limit -- isolates the daily check specifically
        persistQuota(organization.getId(), 1_000_000L, 1000, 1, true);
        persistUsageRecord(organization.getId(), agent.getId(), 10, UsageRequestStatus.SUCCESS);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class)
                .satisfies(ex -> assertThat(((LlmQuotaExceededException) ex).getReason())
                        .isEqualTo(LlmQuotaExceededReason.DAILY_REQUEST_LIMIT));
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void inactiveAgentPreventsProviderCall() {
        Organization organization = persistOrganization("guard-inactive-agent");
        Agent agent = persistAgent(organization.getId(), AgentStatus.INACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, true);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(AgentNotActiveException.class);
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void archivedAgentPreventsProviderCall() {
        Organization organization = persistOrganization("guard-archived-agent");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ARCHIVED);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, true);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(AgentNotActiveException.class);
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void crossTenantAgentAccessIsRejected() {
        Organization organizationA = persistOrganization("guard-tenant-a");
        Organization organizationB = persistOrganization("guard-tenant-b");
        Agent agentInB = persistAgent(organizationB.getId(), AgentStatus.ACTIVE);
        persistQuota(organizationA.getId(), 1_000_000L, 1000, null, true);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organizationA.getId(), agentInB.getId(), List.of()))
                .isInstanceOf(AgentNotFoundException.class);
        verifyNoInteractions(anthropicLlmProvider);
    }

    @Test
    void usageIsRecordedWithCorrectTokenCountsAfterSuccessfulProviderResponse() {
        Organization organization = persistOrganization("guard-record-success");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, true);
        when(anthropicLlmProvider.complete(any())).thenReturn(cannedResponse());

        llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of());

        List<LlmUsageRecord> records = usageRecordRepository.findByOrganizationId(organization.getId());
        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.getStatus()).isEqualTo(UsageRequestStatus.SUCCESS);
        assertThat(record.getAgentId()).isEqualTo(agent.getId());
        assertThat(record.getProvider()).isEqualTo(LlmProviderType.ANTHROPIC);
        assertThat(record.getModel()).isEqualTo("claude-sonnet-5");
        assertThat(record.getInputTokens()).isEqualTo(10);
        assertThat(record.getOutputTokens()).isEqualTo(5);
        assertThat(record.getTotalTokens()).isEqualTo(15);
        assertThat(record.getCreatedAt()).isNotNull();
    }

    @Test
    void providerFailureIsRecordedWithFailureStatusAndZeroTokens() {
        Organization organization = persistOrganization("guard-record-failure");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1000, null, true);
        when(anthropicLlmProvider.complete(any()))
                .thenThrow(new LlmProviderException(LlmProviderType.ANTHROPIC, "simulated provider failure"));

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmProviderException.class);

        List<LlmUsageRecord> records = usageRecordRepository.findByOrganizationId(organization.getId());
        assertThat(records).hasSize(1);
        LlmUsageRecord record = records.get(0);
        assertThat(record.getStatus()).isEqualTo(UsageRequestStatus.FAILURE);
        assertThat(record.getInputTokens()).isZero();
        assertThat(record.getOutputTokens()).isZero();
        assertThat(record.getTotalTokens()).isZero();
    }

    @Test
    void quotaExceededNeverCallsProviderAndNeverRecordsUsage() {
        Organization organization = persistOrganization("guard-no-record-on-reject");
        Agent agent = persistAgent(organization.getId(), AgentStatus.ACTIVE);
        persistQuota(organization.getId(), 1_000_000L, 1, null, true);
        persistUsageRecord(organization.getId(), agent.getId(), 10, UsageRequestStatus.SUCCESS);

        assertThatThrownBy(() -> llmUsageGuard.executeCompletion(organization.getId(), agent.getId(), List.of()))
                .isInstanceOf(LlmQuotaExceededException.class);

        verify(anthropicLlmProvider, never()).complete(any());
        // still just the one pre-existing record -- the rejected attempt added nothing
        assertThat(usageRecordRepository.findByOrganizationId(organization.getId())).hasSize(1);
    }
}
