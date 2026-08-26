package com.aiagent.platform.approval;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.guardrail.GuardrailContext;
import com.aiagent.platform.guardrail.GuardrailEngine;
import com.aiagent.platform.guardrail.PolicyDecision;
import com.aiagent.platform.llm.LlmCompletionResponse;
import com.aiagent.platform.llm.LlmMessage;
import com.aiagent.platform.llm.ToolCall;
import com.aiagent.platform.llm.ToolResult;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.tool.AgentRuntime;
import com.aiagent.platform.tool.AgentRuntimeResult;
import com.aiagent.platform.tool.AgentToolRepository;
import com.aiagent.platform.tool.PendingApproval;
import com.aiagent.platform.tool.Tool;
import com.aiagent.platform.tool.ToolExecutionContext;
import com.aiagent.platform.tool.ToolExecutionPolicy;
import com.aiagent.platform.tool.ToolExecutor;
import com.aiagent.platform.tool.ToolPolicyEngine;
import com.aiagent.platform.tool.ToolRegistry;
import com.aiagent.platform.trace.AgentTraceStatus;
import com.aiagent.platform.trace.TraceRecorder;
import com.aiagent.platform.trace.TraceStepType;
import com.aiagent.platform.whatsapp.WhatsAppOutboundDispatcher;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Owns the full Human-in-the-Loop lifecycle: creating a paused {@link ApprovalRequest} (see
 * {@link #createApprovalRequest}), listing/viewing them (tenant + permission scoped), and
 * approving/rejecting -- which REVALIDATES everything before touching {@link ToolExecutor} and
 * then resumes {@link AgentRuntime}'s paused loop. Depends on {@link AgentRuntime} (to resume),
 * never the other way around -- {@code AgentRuntime}/{@code PendingApproval} have zero knowledge
 * of this class, which is what keeps the two from forming a circular Spring bean dependency (see
 * {@link PendingApproval}'s Javadoc).
 *
 * <p><strong>Never trusts the approval record's stored data for authorization</strong> -- {@link
 * #approve}/{@link #reject} always re-resolve {@code Agent}/{@code Conversation} fresh from their
 * ids, re-check the tool is still registered/enabled, and re-run {@link ToolPolicyEngine} before
 * ever executing anything. An approval is a green light for the human to act on stale
 * information; it is never a bypass around the platform's current, live authorization state (see
 * {@link #reviseAndExecute}).
 *
 * <p><strong>No long-held transaction/HTTP wait for a human:</strong> {@link #createApprovalRequest}
 * is one short transaction. {@link #approve}/{@link #reject} do a second short, optimistic-locked
 * transaction to win the {@code PENDING -> APPROVED}/{@code REJECTED} compare-and-set (see {@link
 * #transitionStatus}) -- concurrent double-approval is resolved by {@code @Version} the exact
 * same way {@code OrganizationLlmQuota} edits already are (a losing concurrent save throws {@code
 * OptimisticLockingFailureException}, mapped globally to 409) -- then the (potentially slow) tool
 * execution + LLM resume call happen with no transaction held, exactly like {@code
 * LlmUsageGuard}/{@code ChatService} already do for the original request.
 */
@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);
    private static final String PERMISSION_APPROVAL_MANAGE = "APPROVAL_MANAGE";
    private static final String INITIATED_BY_AGENT = "AI_AGENT";
    private static final Set<String> SENSITIVE_KEY_FRAGMENTS =
            Set.of("password", "secret", "apikey", "api_key", "token", "authorization", "ssn", "creditcard", "credit_card", "cvv");

    private final ApprovalRequestRepository approvalRequestRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;
    private final AgentToolRepository agentToolRepository;
    private final ToolRegistry toolRegistry;
    private final ToolPolicyEngine toolPolicyEngine;
    private final ToolExecutor toolExecutor;
    private final AgentRuntime agentRuntime;
    private final ObjectMapper objectMapper;
    private final WhatsAppOutboundDispatcher whatsAppOutboundDispatcher;
    private final com.aiagent.platform.instagram.InstagramOutboundDispatcher instagramOutboundDispatcher;
    private final TraceRecorder traceRecorder;
    private final GuardrailEngine guardrailEngine;
    private final TransactionTemplate transactionTemplate;
    private final int expirationMinutes;

    public ApprovalService(
            ApprovalRequestRepository approvalRequestRepository,
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository,
            AgentToolRepository agentToolRepository,
            ToolRegistry toolRegistry,
            ToolPolicyEngine toolPolicyEngine,
            ToolExecutor toolExecutor,
            AgentRuntime agentRuntime,
            ObjectMapper objectMapper,
            WhatsAppOutboundDispatcher whatsAppOutboundDispatcher,
            com.aiagent.platform.instagram.InstagramOutboundDispatcher instagramOutboundDispatcher,
            TraceRecorder traceRecorder,
            GuardrailEngine guardrailEngine,
            PlatformTransactionManager transactionManager,
            @Value("${app.approval.expiration-minutes:30}") int expirationMinutes) {
        this.approvalRequestRepository = approvalRequestRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.agentToolRepository = agentToolRepository;
        this.toolRegistry = toolRegistry;
        this.toolPolicyEngine = toolPolicyEngine;
        this.toolExecutor = toolExecutor;
        this.agentRuntime = agentRuntime;
        this.objectMapper = objectMapper;
        this.whatsAppOutboundDispatcher = whatsAppOutboundDispatcher;
        this.instagramOutboundDispatcher = instagramOutboundDispatcher;
        this.traceRecorder = traceRecorder;
        this.guardrailEngine = guardrailEngine;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.expirationMinutes = expirationMinutes;
    }

    /** Called only by {@code AgentRuntime} (indirectly, via {@code ChatService}) the instant a tool call is paused -- never anything a client can trigger directly. */
    public UUID createApprovalRequest(PendingApproval pending) {
        return createApprovalRequest(pending, null);
    }

    /** {@code traceId} (Phase L, nullable) links this approval back to the {@code AgentTrace} that paused for it, so {@link #reviseAndExecute} can append the resume's steps and finalize the same trace once a human decision resolves it -- see {@code AgentTrace}'s Javadoc. */
    public UUID createApprovalRequest(PendingApproval pending, UUID traceId) {
        return transactionTemplate.execute(status -> {
            ApprovalRequest approval = new ApprovalRequest();
            approval.setOrganizationId(pending.organizationId());
            approval.setAgentId(pending.agentId());
            approval.setConversationId(pending.conversationId());
            approval.setToolName(pending.toolCall().toolName());
            approval.setToolCallId(pending.toolCall().id());
            approval.setRequestedArgumentsJson(redactSensitiveFields(pending.toolCall().argumentsJson()));
            approval.setStatus(ApprovalStatus.PENDING);
            approval.setInitiatedBy(INITIATED_BY_AGENT);
            approval.setExpiresAt(LocalDateTime.now().plusMinutes(expirationMinutes));
            approval.setWorkingMessagesJson(writeJson(pending.workingMessages()));
            approval.setRemainingToolCallsJson(writeJson(pending.remainingToolCalls()));
            approval.setKnowledgeContext(pending.knowledgeContext());
            approval.setMemoryContext(pending.memoryContext());
            approval.setToolCallsExecutedSoFar(pending.toolCallsExecutedSoFar());
            approval.setLoopIterationSoFar(pending.loopIterationSoFar());
            approval.setTraceId(traceId);

            ApprovalRequest saved = approvalRequestRepository.save(approval);
            log.info(
                    "Approval requested approvalId={} organizationId={} agentId={} toolName={}",
                    saved.getId(), saved.getOrganizationId(), saved.getAgentId(), saved.getToolName());
            return saved.getId();
        });
    }

    public List<ApprovalRequest> listApprovals(UUID organizationId, Long userId, ApprovalStatus statusFilter) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return statusFilter != null
                ? approvalRequestRepository.findByOrganizationIdAndStatusOrderByCreatedAtDesc(organizationId, statusFilter)
                : approvalRequestRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId);
    }

    public ApprovalRequest getApproval(UUID organizationId, UUID approvalId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return transactionTemplate.execute(status -> {
            ApprovalRequest approval = requireApproval(organizationId, approvalId);
            expireIfPastDue(approval);
            return approval;
        });
    }

    public ApprovalOutcome approve(UUID organizationId, UUID approvalId, Long reviewerUserId) {
        requireManagePermission(organizationId, reviewerUserId);
        ApprovalRequest approval = transitionStatus(organizationId, approvalId, reviewerUserId, ApprovalStatus.APPROVED, null);
        log.info("Approval approved approvalId={} organizationId={} reviewedBy={}", approval.getId(), organizationId, reviewerUserId);
        return reviseAndExecute(approval, true);
    }

    /** {@code reason} is stored on the approval record for the org's own audit trail (see {@code transitionStatus}) -- it is never surfaced to the model or the end customer; the resumed conversation only ever sees the generic "not approved" result below. */
    public ApprovalOutcome reject(UUID organizationId, UUID approvalId, Long reviewerUserId, String reason) {
        requireManagePermission(organizationId, reviewerUserId);
        ApprovalRequest approval = transitionStatus(organizationId, approvalId, reviewerUserId, ApprovalStatus.REJECTED, reason);
        log.info("Approval rejected approvalId={} organizationId={} reviewedBy={}", approval.getId(), organizationId, reviewerUserId);
        return reviseAndExecute(approval, false);
    }

    private void requireManagePermission(UUID organizationId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_APPROVAL_MANAGE);
    }

    /**
     * The one place a {@code PENDING} approval leaves that status -- a short, optimistic-locked
     * transaction so exactly one of two concurrent admins clicking Approve/Reject wins; the loser
     * gets {@link ApprovalNotActionableException} (mapped to 409, see {@code
     * GlobalExceptionHandler}) via the SAME {@code @Version} mismatch mechanism {@code
     * OrganizationLlmQuota} edits already rely on. Also lazily expires a stale {@code PENDING}
     * row before checking, so an admin cannot approve/reject something that should already be
     * {@code EXPIRED}.
     */
    private ApprovalRequest transitionStatus(
            UUID organizationId, UUID approvalId, Long reviewerUserId, ApprovalStatus newStatus, String rejectionReason) {
        // Two SEPARATE transactions, deliberately: expiring a stale row must actually COMMIT even
        // when this method goes on to throw ApprovalNotActionableException immediately afterward
        // -- if both happened in one transaction, the exception would roll the expiry back too,
        // leaving the row incorrectly PENDING forever.
        ApprovalRequest afterExpiryCheck = transactionTemplate.execute(status -> {
            ApprovalRequest approval = requireApproval(organizationId, approvalId);
            expireIfPastDue(approval);
            return approval;
        });
        if (afterExpiryCheck.getStatus() != ApprovalStatus.PENDING) {
            throw new ApprovalNotActionableException();
        }

        return transactionTemplate.execute(status -> {
            ApprovalRequest approval = requireApproval(organizationId, approvalId);
            if (approval.getStatus() != ApprovalStatus.PENDING) {
                throw new ApprovalNotActionableException();
            }
            approval.setStatus(newStatus);
            approval.setReviewedBy(reviewerUserId);
            approval.setReviewedAt(LocalDateTime.now());
            if (rejectionReason != null) {
                approval.setRejectionReason(rejectionReason);
            }
            return approvalRequestRepository.save(approval);
        });
    }

    /**
     * Runs entirely OUTSIDE a transaction (tool execution + an LLM call can both be slow network
     * round-trips) -- only the final status/result write at the end is a short transaction. Never
     * trusts {@code approval}'s stored ids as authorization: {@code Agent}/{@code Conversation}
     * are re-resolved fresh here, and the tool's current registration/enablement/policy are
     * re-checked immediately before any execution, exactly matching the phase's revalidation
     * requirement.
     */
    private ApprovalOutcome reviseAndExecute(ApprovalRequest approval, boolean wasApproved) {
        Optional<Agent> agent = agentRepository.findByIdAndOrganizationId(approval.getAgentId(), approval.getOrganizationId());
        Optional<Conversation> conversation = agent.flatMap(
                a -> conversationRepository.findByIdAndAgentId(approval.getConversationId(), a.getId()));
        if (agent.isEmpty() || conversation.isEmpty()) {
            finalizeStatus(approval.getId(), ApprovalStatus.FAILED, null);
            traceRecorder.finalizeTrace(approval.getTraceId(), AgentTraceStatus.FAILED, "AGENT_OR_CONVERSATION_GONE", "This action could not be completed.");
            return ApprovalOutcome.failed(approval.getId(), "This action could not be completed.");
        }

        ToolResult resolvedResult;
        ApprovalStatus finalStatus;
        if (!wasApproved) {
            resolvedResult = ToolResult.failure(approval.getToolCallId(), approval.getToolName(), "This action was not approved.");
            finalStatus = ApprovalStatus.REJECTED;
        } else {
            RevalidationOutcome revalidation = revalidateTool(
                    approval.getOrganizationId(), agent.get().getId(), conversation.get().getId(), approval.getToolName(),
                    approval.getRequestedArgumentsJson());
            if (!revalidation.permitted()) {
                resolvedResult = ToolResult.failure(approval.getToolCallId(), approval.getToolName(), revalidation.safeReason());
                finalStatus = ApprovalStatus.FAILED;
                // Phase M: makes "policy changed after this approval was created" visible in the
                // trace, distinct from a normal APPROVAL step -- see the phase's own explicit
                // "policy changed after approval" / "stale policy during approval" requirement.
                traceRecorder.recordStep(approval.getTraceId(), TraceStepType.GUARDRAIL, "policy_changed_since_approval", false, 0, null, revalidation.safeReason(), null);
            } else {
                ToolExecutionContext context = new ToolExecutionContext(
                        approval.getOrganizationId(), agent.get().getId(), conversation.get().getId(), conversation.get().getVisitorId(),
                        UUID.randomUUID().toString());
                ToolCall call = new ToolCall(approval.getToolCallId(), approval.getToolName(), approval.getRequestedArgumentsJson());
                resolvedResult = toolExecutor.execute(call, context);
                finalStatus = resolvedResult.success() ? ApprovalStatus.EXECUTED : ApprovalStatus.FAILED;
            }
        }

        List<LlmMessage> workingMessages = readMessages(approval.getWorkingMessagesJson());
        List<ToolCall> remainingCalls = readToolCalls(approval.getRemainingToolCallsJson());

        UUID traceId = approval.getTraceId();
        traceRecorder.recordStep(
                traceId, TraceStepType.APPROVAL, approval.getToolName(), wasApproved, 0,
                approval.getRequestedArgumentsJson(), resolvedResult.resultJson(), resolvedResult.errorMessage());

        AgentRuntimeResult resumeResult;
        try {
            resumeResult = agentRuntime.resume(
                    agent.get(), conversation.get(), workingMessages, approval.getMemoryContext(), approval.getKnowledgeContext(),
                    resolvedResult, remainingCalls, approval.getToolCallsExecutedSoFar(), approval.getLoopIterationSoFar());
        } catch (RuntimeException ex) {
            finalizeStatus(approval.getId(), ApprovalStatus.FAILED, resolvedResult);
            traceRecorder.finalizeTrace(traceId, AgentTraceStatus.FAILED, ex.getClass().getSimpleName(), "Resuming the agent after approval failed.");
            throw ex;
        }
        traceRecorder.recordRuntimeSteps(traceId, resumeResult.steps());

        if (resumeResult.isPendingApproval()) {
            UUID nextApprovalId = createApprovalRequest(resumeResult.pendingApproval(), traceId);
            finalizeStatus(approval.getId(), finalStatus, resolvedResult);
            traceRecorder.finalizeTrace(traceId, AgentTraceStatus.APPROVAL_PAUSED, null, null);
            return ApprovalOutcome.approvalRequired(
                    approval.getId(), nextApprovalId, "This request needs a quick review before it can be completed.");
        }

        ConversationMessage assistantMessage = persistAssistantMessage(conversation.get().getId(), resumeResult.response());
        finalizeStatus(approval.getId(), finalStatus, resolvedResult);
        traceRecorder.recordStep(traceId, TraceStepType.FINAL_RESPONSE, "assistant_message", true, 0, null, resumeResult.response().text(), null);
        traceRecorder.finalizeTrace(traceId, AgentTraceStatus.COMPLETED, null, null);
        // Best-effort, never-throwing: the human reviewer who approved/rejected this is not the
        // original customer, and for a WhatsApp/Instagram-originated conversation there is no
        // still-open HTTP response to return this to (the original webhook request/response cycle
        // ended long ago) -- this is the only way the resumed final answer ever reaches that
        // customer. Each dispatcher is a no-op for every conversation it doesn't own (see
        // WhatsAppOutboundDispatcher/InstagramOutboundDispatcher's Javadoc) -- calling both
        // unconditionally is exactly how this extends to N channels without a channel switch here.
        whatsAppOutboundDispatcher.dispatchFinalResponse(conversation.get(), resumeResult.response().text());
        instagramOutboundDispatcher.dispatchFinalResponse(conversation.get(), resumeResult.response().text());
        return ApprovalOutcome.completed(approval.getId(), assistantMessage);
    }

    private record RevalidationOutcome(boolean permitted, String safeReason) {
        static RevalidationOutcome allowed() {
            return new RevalidationOutcome(true, null);
        }

        static RevalidationOutcome denied(String reason) {
            return new RevalidationOutcome(false, reason);
        }
    }

    /** Re-checks everything that could have changed between "a human clicked Approve" and "right now" -- see the class Javadoc. */
    /**
     * Re-checks everything that could have changed between "a human clicked Approve" and "right
     * now" -- see the class Javadoc -- INCLUDING organization/agent guardrail policy (Phase M).
     * A policy edited AFTER this approval was originally created (e.g. an operator adds a blocked
     * email domain, or flips {@code requireApprovalForAllTools} to stricter) is caught here, not
     * the stale policy snapshot from when the approval was first paused -- see the phase's own
     * explicit "do not trust policy state captured when approval was created" requirement.
     */
    private RevalidationOutcome revalidateTool(UUID organizationId, UUID agentId, UUID conversationId, String toolName, String argumentsJson) {
        Optional<Tool> tool = toolRegistry.get(toolName);
        if (tool.isEmpty()) {
            return RevalidationOutcome.denied("This action is no longer available.");
        }
        boolean stillEnabled = agentToolRepository.findByAgentIdAndToolName(agentId, toolName)
                .map(agentTool -> Boolean.TRUE.equals(agentTool.getEnabled()))
                .orElse(false);
        if (!stillEnabled) {
            return RevalidationOutcome.denied("This action is no longer enabled for this agent.");
        }
        ToolExecutionPolicy currentPolicy = toolPolicyEngine.decide(agentId, toolName);
        PolicyDecision guardrailDecision = guardrailEngine.evaluateToolExecution(
                GuardrailContext.forTool(organizationId, agentId, conversationId, false, toolName, argumentsJson));
        boolean guardrailBlocks = switch (guardrailDecision.action()) {
            case DENY, ESCALATE, BLOCK_AND_RESPOND -> true;
            case REQUIRE_APPROVAL, ALLOW, REDACT -> false;
        };
        if (currentPolicy == ToolExecutionPolicy.DENY || guardrailBlocks) {
            return RevalidationOutcome.denied("This action is no longer permitted.");
        }
        return RevalidationOutcome.allowed();
    }

    private void finalizeStatus(UUID approvalId, ApprovalStatus status, ToolResult executionResult) {
        transactionTemplate.executeWithoutResult(txStatus -> {
            ApprovalRequest approval = approvalRequestRepository.findById(approvalId)
                    .orElseThrow(() -> new IllegalStateException("Approval disappeared mid-flight: " + approvalId));
            approval.setStatus(status);
            if (executionResult != null) {
                approval.setExecutionResultJson(writeJson(executionResult));
                approval.setExecutedAt(LocalDateTime.now());
            }
            approvalRequestRepository.save(approval);
        });
    }

    private ConversationMessage persistAssistantMessage(UUID conversationId, LlmCompletionResponse response) {
        return transactionTemplate.execute(status -> {
            ConversationMessage assistantMessage = new ConversationMessage();
            assistantMessage.setConversationId(conversationId);
            assistantMessage.setRole(ConversationMessageRole.ASSISTANT);
            assistantMessage.setContent(response.text());
            assistantMessage.setTokenCount(response.outputTokens());
            return conversationMessageRepository.save(assistantMessage);
        });
    }

    private ApprovalRequest requireApproval(UUID organizationId, UUID approvalId) {
        return approvalRequestRepository.findByIdAndOrganizationId(approvalId, organizationId).orElseThrow(ApprovalNotFoundException::new);
    }

    private void expireIfPastDue(ApprovalRequest approval) {
        if (approval.getStatus() == ApprovalStatus.PENDING && approval.getExpiresAt().isBefore(LocalDateTime.now())) {
            approval.setStatus(ApprovalStatus.EXPIRED);
            approvalRequestRepository.save(approval);
        }
    }

    /**
     * Best-effort: any field whose name contains a common secret-ish fragment (case-insensitive)
     * has its value replaced before this is ever persisted -- see the class Javadoc for why the
     * SAME (redacted) value is then also what re-execution after approval uses, and the
     * documented limitation that follows from that. Malformed JSON is stored as-is rather than
     * failing approval creation over a cosmetic concern.
     */
    private String redactSensitiveFields(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return argumentsJson;
        }
        try {
            JsonNode node = objectMapper.readTree(argumentsJson);
            if (!(node instanceof ObjectNode objectNode)) {
                return argumentsJson;
            }
            for (String field : List.copyOf(objectNode.propertyNames())) {
                String lower = field.toLowerCase();
                if (SENSITIVE_KEY_FRAGMENTS.stream().anyMatch(lower::contains)) {
                    objectNode.put(field, "[REDACTED]");
                }
            }
            return objectMapper.writeValueAsString(objectNode);
        } catch (RuntimeException ex) {
            return argumentsJson;
        }
    }

    private String writeJson(Object value) {
        return objectMapper.writeValueAsString(value);
    }

    private List<LlmMessage> readMessages(String json) {
        return objectMapper.readValue(json, objectMapper.getTypeFactory().constructCollectionType(List.class, LlmMessage.class));
    }

    private List<ToolCall> readToolCalls(String json) {
        return objectMapper.readValue(json, objectMapper.getTypeFactory().constructCollectionType(List.class, ToolCall.class));
    }
}
