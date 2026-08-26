package com.aiagent.platform.llm;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentNotActiveException;
import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Implements the pre-LLM-call flow: identify agent -> resolve organization -> check agent
 * status -> check organization quota -> check request limits -> only if allowed, call the
 * {@link LlmProvider} -> record actual token usage -> return the response.
 *
 * <p>Deliberately takes {@code (organizationId, agentId)} rather than an
 * {@code AuthenticatedUser}: the eventual production caller of this flow is an anonymous
 * website visitor talking to an embedded chat widget. Tenant isolation here is enforced by
 * requiring the agent to be resolved strictly scoped to the given organization (via {@link
 * AgentRepository#findByIdAndOrganizationId}) -- an agentId that belongs to a different
 * organization is treated as not found, exactly like the existing Agent APIs. Any caller that
 * DOES have an authenticated platform user (e.g. a future "preview my agent" feature) is
 * expected to resolve {@code organizationId} via {@code OrganizationMembershipService} first,
 * exactly as {@code AgentService} already does, before calling here.
 *
 * <p><strong>Transaction boundaries:</strong> {@link #executeCompletion} deliberately does NOT
 * hold a database transaction open across the (potentially slow, network-bound) provider call.
 * It uses an injected {@link TransactionTemplate} -- not {@code @Transactional} on this class's
 * own methods -- for exactly two short, separate transactions: the pre-check-and-reserve
 * (resolve agent, verify status, check quota, reserve a usage-record row) and the post-call
 * usage finalization. {@code @Transactional} on a method called via {@code this.} from within
 * the same class would silently not apply at all (Spring AOP self-invocation), which is the
 * other reason this uses the template directly rather than splitting into more annotated
 * methods on this bean. Uses the template's default {@code PROPAGATION_REQUIRED} (not {@code
 * REQUIRES_NEW}): in production, with no outer transaction active, each block still starts its
 * own short transaction; joining an existing transaction when one legitimately is active (as
 * every test in this codebase relies on, via class-level {@code @Transactional}
 * rollback-per-test) is the correct, compatible behavior.
 *
 * <p><strong>Quota race-condition fix:</strong> the pre-check-and-reserve transaction takes a
 * {@code SELECT ... FOR UPDATE} lock on the organization's {@link OrganizationLlmQuota} row
 * (see {@link OrganizationLlmQuotaRepository#findByOrganizationIdForUpdate}) before validating
 * limits, and -- still inside that same locked transaction, before it commits -- inserts a
 * {@link UsageRequestStatus#PENDING} placeholder {@link LlmUsageRecord}. That placeholder is a
 * real, counted row the moment it's inserted, so a second concurrent request for the same
 * organization blocks on the row lock and, once it acquires it, re-evaluates the request count
 * *including* the first request's reservation -- closing the check-then-act gap that otherwise
 * let concurrent requests all observe "under limit" before any of them committed. The lock is
 * released at that transaction's commit, which happens before the provider is ever called, so
 * the provider call itself still runs with no transaction (and no lock) held. A separate, later
 * short transaction finalizes the same row to {@code SUCCESS}/{@code FAILURE} with the real
 * token counts once the provider responds (or throws). The public {@link #checkQuota} method
 * (a side-effect-free "is this currently allowed" check with no locking or reservation) is
 * intentionally unaffected by any of this -- it never reserves a slot for any request.
 *
 * <p><strong>Known limitation:</strong> if the process crashes or is killed between reserving
 * and finalizing a usage record, that row is permanently stuck at {@code PENDING} and
 * permanently consumes one unit of the organization's request quota (it is still counted by
 * every request-count query, which does not filter by status). This is an accepted tradeoff for
 * this phase, not a silent bug: a production deployment should periodically reconcile or expire
 * long-stuck {@code PENDING} rows (e.g. a scheduled job finalizing any row older than a few
 * minutes to {@code FAILURE}). Token-limit enforcement remains inherently post-hoc regardless --
 * actual token cost is unknown until the provider responds, so two concurrent requests that both
 * pass the token check before either's real usage is recorded can still jointly exceed the
 * token limit; only the request-*count* limit is made fully race-free by the reservation above.
 */
@Service
public class LlmUsageGuard {

    private final AgentRepository agentRepository;
    private final OrganizationLlmQuotaRepository quotaRepository;
    private final LlmUsageRecordRepository usageRecordRepository;
    private final List<LlmProvider> providers;
    private final TransactionTemplate transactionTemplate;

    public LlmUsageGuard(
            AgentRepository agentRepository,
            OrganizationLlmQuotaRepository quotaRepository,
            LlmUsageRecordRepository usageRecordRepository,
            List<LlmProvider> providers,
            PlatformTransactionManager transactionManager) {
        this.agentRepository = agentRepository;
        this.quotaRepository = quotaRepository;
        this.usageRecordRepository = usageRecordRepository;
        this.providers = providers;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public LlmCompletionResponse executeCompletion(UUID organizationId, UUID agentId, List<LlmMessage> messages) {
        return executeCompletion(organizationId, agentId, messages, null);
    }

    /**
     * Same as {@link #executeCompletion(UUID, UUID, List)}, with one addition:
     * {@code knowledgeContext}, when non-blank, is appended after the agent's own system prompt
     * as a clearly separated "KNOWLEDGE CONTEXT" section (see {@link #buildSystemPrompt}) --
     * retrieved by {@code RetrievalService}/{@code ChatService} for agents that have knowledge
     * bases attached. {@code null}/blank preserves this method's existing behavior exactly (the
     * system prompt sent to the provider is unchanged), which is what {@link
     * #executeCompletion(UUID, UUID, List)} above still does for every existing caller -- every
     * other part of this method (quota check/reservation/finalization) is completely unchanged.
     */
    public LlmCompletionResponse executeCompletion(
            UUID organizationId, UUID agentId, List<LlmMessage> messages, String knowledgeContext) {
        return executeCompletion(organizationId, agentId, messages, knowledgeContext, List.of());
    }

    /**
     * Same as {@link #executeCompletion(UUID, UUID, List, String)}, with one addition: {@code
     * tools}, when non-empty, is offered to the provider so the model may request one of them
     * instead of (or alongside) a text answer -- see {@code
     * com.aiagent.platform.tool.AgentRuntime}, which calls this once per round-trip of its tool
     * loop, so a multi-step tool conversation naturally produces one full quota
     * reservation/finalization cycle per LLM call, exactly like any other call here. Empty
     * preserves every other overload's exact behavior (no {@code "tools"} field is ever added to
     * the wire request -- see each provider's {@code buildRequestBody}).
     */
    public LlmCompletionResponse executeCompletion(
            UUID organizationId, UUID agentId, List<LlmMessage> messages, String knowledgeContext, List<ToolDefinition> tools) {
        return executeCompletion(organizationId, agentId, messages, null, knowledgeContext, tools);
    }

    /**
     * Same as {@link #executeCompletion(UUID, UUID, List, String, List)}, with one addition:
     * {@code memoryContext}, when non-blank, is appended as its own clearly separated "MEMORY
     * CONTEXT" section -- positioned BEFORE "KNOWLEDGE CONTEXT" (see {@link #buildSystemPrompt}),
     * matching the phase's own required prompt section ordering (system instructions, memory,
     * knowledge, then conversation/tool messages, which are never part of the system prompt at
     * all). {@code null}/blank preserves every other overload's exact behavior. Retrieved by
     * {@code MemoryRetrievalService} via {@code ChatService}/{@code AgentRuntime}, exactly
     * mirroring how {@code knowledgeContext} already flows through this same method.
     */
    public LlmCompletionResponse executeCompletion(
            UUID organizationId,
            UUID agentId,
            List<LlmMessage> messages,
            String memoryContext,
            String knowledgeContext,
            List<ToolDefinition> tools) {
        return executeCompletion(organizationId, agentId, messages, memoryContext, knowledgeContext, tools, null);
    }

    /**
     * Same as {@link #executeCompletion(UUID, UUID, List, String, String, List)}, with one
     * addition: {@code routeOverride}, when non-null, is used INSTEAD of the agent's own
     * configured {@code provider}/{@code model} for this one call -- the ONLY seam {@code
     * ModelRouter} (Phase N) has into this class. {@code null} (what every pre-Phase-N caller,
     * and every {@code ModelRoutingMode#FIXED} agent, still effectively gets) preserves the
     * original behavior byte-for-byte: the agent's own configuration is used, exactly as before.
     *
     * <p><strong>Hard safety boundary (never weakened by this addition):</strong> quota checking,
     * reservation, and finalization are completely unchanged -- they still resolve/lock/validate
     * the SAME {@link OrganizationLlmQuota} row and insert/finalize the SAME {@link
     * LlmUsageRecord}, just tagged with whichever provider/model actually ends up being called
     * (the override, if present, or the agent's own). {@code ModelRouter} never sees, and cannot
     * influence, any of that -- see its own Javadoc.
     */
    public LlmCompletionResponse executeCompletion(
            UUID organizationId,
            UUID agentId,
            List<LlmMessage> messages,
            String memoryContext,
            String knowledgeContext,
            List<ToolDefinition> tools,
            com.aiagent.platform.router.ModelRouteOverride routeOverride) {
        ReservedRequest reserved = transactionTemplate.execute(status -> {
            Agent resolved = agentRepository.findByIdAndOrganizationId(agentId, organizationId)
                    .orElseThrow(AgentNotFoundException::new);
            if (resolved.getStatus() != AgentStatus.ACTIVE) {
                throw new AgentNotActiveException();
            }

            OrganizationLlmQuota quota = quotaRepository.findByOrganizationIdForUpdate(organizationId)
                    .orElseThrow(() -> new LlmQuotaExceededException(LlmQuotaExceededReason.NO_QUOTA_CONFIGURED));
            validateQuota(organizationId, quota);

            LlmProviderType effectiveProvider = routeOverride != null ? routeOverride.provider() : resolved.getProvider();
            String effectiveModel = routeOverride != null ? routeOverride.model() : resolved.getModel();
            LlmUsageRecord reservation = reserveUsageRecord(organizationId, agentId, effectiveProvider, effectiveModel);
            return new ReservedRequest(resolved, reservation.getId());
        });

        Agent agent = reserved.agent();
        LlmProviderType effectiveProvider = routeOverride != null ? routeOverride.provider() : agent.getProvider();
        String effectiveModel = routeOverride != null ? routeOverride.model() : agent.getModel();
        LlmProvider provider = resolveProvider(effectiveProvider);
        LlmCompletionRequest request = new LlmCompletionRequest(
                effectiveModel,
                buildSystemPrompt(agent.getSystemPrompt(), memoryContext, knowledgeContext),
                messages,
                agent.getTemperature(),
                agent.getMaxTokens(),
                tools);

        LlmCompletionResponse response;
        try {
            response = provider.complete(request);
        } catch (RuntimeException ex) {
            transactionTemplate.executeWithoutResult(status -> finalizeUsage(
                    reserved.usageRecordId(), effectiveProvider, effectiveModel, 0, 0, 0, UsageRequestStatus.FAILURE));
            throw ex;
        }

        transactionTemplate.executeWithoutResult(status -> finalizeUsage(
                reserved.usageRecordId(),
                response.provider(),
                response.model(),
                response.inputTokens(),
                response.outputTokens(),
                response.totalTokens(),
                UsageRequestStatus.SUCCESS));

        return response;
    }

    /**
     * Retrieved memory/knowledge are always clearly separated from the agent's own instructions
     * -- never blindly concatenated -- so the model (and anyone reading a transcript) can always
     * tell them apart, in a fixed order: SYSTEM INSTRUCTIONS, then MEMORY CONTEXT, then KNOWLEDGE
     * CONTEXT (matching the phase's own required section ordering). Both context blocks are
     * already fully formatted (prompt-injection framing included) by their respective callers --
     * see {@code MemoryContext#toPromptBlock()}/{@code RetrievedContext#toPromptBlock()} -- this
     * method only places each under its own labeled section. Blank/{@code null} for both leaves
     * {@code agentInstructions} completely unchanged, which is what every pre-RAG/pre-memory
     * caller still gets.
     */
    /** {@code static} and now package-external-visible (widened from {@code private}) specifically so {@code RealtimeAgentTurn} -- which calls {@code StreamingLlmProvider} directly rather than through {@link #executeCompletion} -- assembles the EXACT SAME "SYSTEM INSTRUCTIONS / MEMORY CONTEXT / KNOWLEDGE CONTEXT" prompt shape, never a second, possibly-drifted copy of this formatting. */
    public static String buildSystemPrompt(String agentInstructions, String memoryContext, String knowledgeContext) {
        boolean hasMemory = memoryContext != null && !memoryContext.isBlank();
        boolean hasKnowledge = knowledgeContext != null && !knowledgeContext.isBlank();
        if (!hasMemory && !hasKnowledge) {
            return agentInstructions;
        }
        StringBuilder builder = new StringBuilder("SYSTEM INSTRUCTIONS\n\n").append(agentInstructions);
        if (hasMemory) {
            builder.append("\n\nMEMORY CONTEXT\n\n").append(memoryContext);
        }
        if (hasKnowledge) {
            builder.append("\n\nKNOWLEDGE CONTEXT\n\n").append(knowledgeContext);
        }
        return builder.toString();
    }

    /**
     * The streaming counterpart of {@link #executeCompletion}'s pre-check-and-reserve step --
     * used by {@code RealtimeLlmStreamingService} so a streamed generation is subject to the
     * EXACT SAME quota check/reservation transaction as a normal completion, never a second,
     * unguarded accounting path. Callers must eventually call {@link
     * #finalizeStreamingCompletion} with the real token counts (success or failure) exactly once.
     */
    public ReservedRequest reserveForStreamingCompletion(UUID organizationId, UUID agentId) {
        return transactionTemplate.execute(status -> {
            Agent resolved = agentRepository.findByIdAndOrganizationId(agentId, organizationId)
                    .orElseThrow(AgentNotFoundException::new);
            if (resolved.getStatus() != AgentStatus.ACTIVE) {
                throw new AgentNotActiveException();
            }
            OrganizationLlmQuota quota = quotaRepository.findByOrganizationIdForUpdate(organizationId)
                    .orElseThrow(() -> new LlmQuotaExceededException(LlmQuotaExceededReason.NO_QUOTA_CONFIGURED));
            validateQuota(organizationId, quota);
            LlmUsageRecord reservation = reserveUsageRecord(organizationId, agentId, resolved.getProvider(), resolved.getModel());
            return new ReservedRequest(resolved, reservation.getId());
        });
    }

    /** Finalizes a reservation obtained from {@link #reserveForStreamingCompletion} -- reuses the exact same finalize transaction {@link #executeCompletion} itself uses, so streamed and non-streamed usage is recorded identically. */
    public void finalizeStreamingCompletion(
            ReservedRequest reservation, LlmProviderType provider, String model, int inputTokens, int outputTokens, int totalTokens, UsageRequestStatus status) {
        transactionTemplate.executeWithoutResult(txStatus ->
                finalizeUsage(reservation.usageRecordId(), provider, model, inputTokens, outputTokens, totalTokens, status));
    }

    /**
     * The pre-check on its own, exposed separately so callers/tests can verify "is this
     * request currently allowed" without needing a real (or mocked) provider call. Does NOT
     * assume the current request's own token cost is known in advance -- it only checks
     * request counts and cumulative historical token usage, both of which are knowable before
     * calling the provider.
     */
    public void checkQuota(UUID organizationId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrganizationLlmQuota quota = quotaRepository.findByOrganizationId(organizationId)
                    .orElseThrow(() -> new LlmQuotaExceededException(LlmQuotaExceededReason.NO_QUOTA_CONFIGURED));
            validateQuota(organizationId, quota);
        });
    }

    /**
     * Pure validation, no locking and no side effect -- shared by the public, unlocked {@link
     * #checkQuota} and the locked check-and-reserve step in {@link #executeCompletion}. Callers
     * are responsible for fetching {@code quota} however is appropriate for their own locking
     * needs (see the two call sites).
     */
    private void validateQuota(UUID organizationId, OrganizationLlmQuota quota) {
        if (!quota.isEnabled()) {
            throw new LlmQuotaExceededException(LlmQuotaExceededReason.QUOTA_DISABLED);
        }

        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        long monthlyTokens = usageRecordRepository.sumTotalTokensByOrganizationIdSince(organizationId, startOfMonth);
        if (monthlyTokens >= quota.getMonthlyTokenLimit()) {
            throw new LlmQuotaExceededException(LlmQuotaExceededReason.MONTHLY_TOKEN_LIMIT);
        }

        // Counts every row regardless of status (SUCCESS/FAILURE/PENDING) -- a reserved-but-not-
        // yet-finalized request already consumed a request slot the instant it was reserved,
        // exactly like a failed attempt already does; see the class Javadoc's race-condition note.
        long monthlyRequests = usageRecordRepository.countByOrganizationIdAndCreatedAtGreaterThanEqual(organizationId, startOfMonth);
        if (monthlyRequests >= quota.getMonthlyRequestLimit()) {
            throw new LlmQuotaExceededException(LlmQuotaExceededReason.MONTHLY_REQUEST_LIMIT);
        }

        if (quota.getDailyRequestLimit() != null) {
            LocalDateTime startOfDay = LocalDate.now().atStartOfDay();
            long dailyRequests = usageRecordRepository.countByOrganizationIdAndCreatedAtGreaterThanEqual(organizationId, startOfDay);
            if (dailyRequests >= quota.getDailyRequestLimit()) {
                throw new LlmQuotaExceededException(LlmQuotaExceededReason.DAILY_REQUEST_LIMIT);
            }
        }
    }

    /**
     * Resolved lazily, at the point a call is actually about to be made -- never cached at
     * construction time. This keeps provider resolution honest (always reflects each
     * provider's current {@code getProviderType()}) and, for tests, means a mocked provider is
     * never touched at all for requests that get rejected before reaching this point.
     */
    private LlmProvider resolveProvider(LlmProviderType type) {
        return providers.stream()
                .filter(p -> p.getProviderType() == type)
                .findFirst()
                .orElseThrow(() -> new LlmProviderException(type, "No provider implementation registered for " + type));
    }

    /**
     * Inserts the {@code PENDING} placeholder that makes the request-count check-then-act
     * atomic (see the class Javadoc). Called only after {@link #validateQuota} has already
     * passed, and only while the caller still holds the quota row's pessimistic lock -- so this
     * insert is visible to the next concurrent request the instant this transaction commits.
     */
    private LlmUsageRecord reserveUsageRecord(UUID organizationId, UUID agentId, LlmProviderType provider, String model) {
        LlmUsageRecord record = new LlmUsageRecord();
        record.setOrganizationId(organizationId);
        record.setAgentId(agentId);
        record.setProvider(provider);
        record.setModel(model);
        record.setInputTokens(0);
        record.setOutputTokens(0);
        record.setTotalTokens(0);
        record.setStatus(UsageRequestStatus.PENDING);
        return usageRecordRepository.save(record);
    }

    /** Updates the previously-reserved row in place with the real outcome -- never inserts a second row for the same request. */
    private void finalizeUsage(
            UUID usageRecordId,
            LlmProviderType provider,
            String model,
            int inputTokens,
            int outputTokens,
            int totalTokens,
            UsageRequestStatus status) {
        LlmUsageRecord record = usageRecordRepository.findById(usageRecordId)
                .orElseThrow(() -> new IllegalStateException("Reserved usage record not found: " + usageRecordId));
        record.setProvider(provider);
        record.setModel(model);
        record.setInputTokens(inputTokens);
        record.setOutputTokens(outputTokens);
        record.setTotalTokens(totalTokens);
        record.setStatus(status);
        usageRecordRepository.save(record);
    }

    /** {@code agent} is exposed so a streaming caller can read its model/provider without a second lookup -- never mutated by callers outside this class. */
    public record ReservedRequest(Agent agent, UUID usageRecordId) {
    }
}
