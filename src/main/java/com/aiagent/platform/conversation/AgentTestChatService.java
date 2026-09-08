package com.aiagent.platform.conversation;

import com.aiagent.platform.agent.AgentNotFoundException;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Authenticated, organization-scoped equivalent of the public {@link ChatController} for the AI
 * Employee Builder's "Test" step (Phase R3). Reuses {@link ChatService}'s existing {@code
 * dryRun=true} overload (previously exercised only by the evaluation runner) rather than
 * introducing a second AI execution pipeline: {@code dryRun=true} still creates/persists a real
 * {@link Conversation}, still calls the real {@code AgentRuntime}, guardrails, and quota
 * enforcement -- the only difference from an ordinary customer message is that costly/external
 * tools see a dry-run {@code ToolExecutionContext} flag, and the trace is tagged EVALUATION
 * instead of CHAT (see {@link ChatService#sendMessage(UUID, UUID, String, boolean)}'s own
 * Javadoc).
 *
 * <p>The public {@code /api/public/agents/{agentId}/chat} endpoint deliberately is NOT reused
 * here: it is unauthenticated and never verifies the caller belongs to the agent's organization,
 * which is exactly the check an authenticated builder feature must not skip (see Phase R3's own
 * "never allow the builder to bypass existing security checks" requirement). Authorization
 * (organization membership + {@code AGENT_MANAGE} + "this agent actually belongs to this
 * organization") is therefore checked here, in a short transaction, BEFORE the slow external LLM
 * call runs -- mirroring {@link ChatService#sendMessage}'s own "short DB transaction, LLM call
 * outside any transaction" shape. This method is deliberately not annotated {@code @Transactional}
 * as a whole for the same reason.
 */
@Service
public class AgentTestChatService {

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final ChatService chatService;
    private final TransactionTemplate transactionTemplate;

    public AgentTestChatService(
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            ChatService chatService,
            PlatformTransactionManager transactionManager) {
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.chatService = chatService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ChatService.ChatResult sendTestMessage(
            UUID organizationId, UUID agentId, Long userId, UUID conversationId, String message) {
        transactionTemplate.executeWithoutResult(status -> {
            OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
            organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
            organizationMembershipService.requireActiveOrganization(membership.getOrganization());
            agentRepository.findByIdAndOrganizationId(agentId, organizationId).orElseThrow(AgentNotFoundException::new);
        });
        return chatService.sendMessage(agentId, conversationId, message, true);
    }
}
