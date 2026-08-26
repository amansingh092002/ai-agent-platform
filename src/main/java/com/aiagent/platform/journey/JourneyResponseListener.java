package com.aiagent.platform.journey;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Section 13's mandatory customer-response cancellation: when a customer replies on any channel
 * while a journey is still waiting to send its next automated follow-up, that pending step must
 * never fire -- the live conversation (already running through the normal, unmodified {@code
 * ChatService}/{@code AgentRuntime} pipeline) takes precedence. Called from {@code
 * WhatsAppChatService#handleInboundMessage}/{@code InstagramChatService#handleInboundMessage}
 * (see those classes' one-line hook, mirroring Phase P's {@code ApprovalService} integration
 * point exactly) -- {@code VOICE} inbound cancellation is a documented V1 limitation (Voice's
 * real-time streaming pipeline has no equivalent single choke point -- see the phase report).
 *
 * <p><strong>V1 behavior is deliberately simple, not adaptive re-branching:</strong> a genuine
 * customer reply ends automated progression for that execution entirely (marked {@code
 * COMPLETED}, reason {@code CUSTOMER_RESPONDED}) rather than attempting to re-route mid-journey --
 * see the phase's own "journey may transition based on the new business event" requirement, which
 * this satisfies via the simplest safe interpretation: the customer is now in a live, human/agent-
 * handled conversation, so there is nothing further for the automated journey to responsibly do.
 * Never merely pauses indefinitely (the phase's own explicit "do not merely pause" requirement).
 */
@Component
public class JourneyResponseListener {

    private static final Logger log = LoggerFactory.getLogger(JourneyResponseListener.class);
    private static final List<JourneyExecutionStatus> CANCELABLE_STATUSES = List.of(JourneyExecutionStatus.PENDING);

    private final CustomerIdentityService customerIdentityService;
    private final JourneyExecutionRepository executionRepository;
    private final TransactionTemplate transactionTemplate;

    public JourneyResponseListener(
            CustomerIdentityService customerIdentityService, JourneyExecutionRepository executionRepository, PlatformTransactionManager transactionManager) {
        this.customerIdentityService = customerIdentityService;
        this.executionRepository = executionRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Never throws -- called inline from the real-time inbound message path, which must never fail because journey bookkeeping had a problem. */
    public void onCustomerReplied(UUID organizationId, ConversationChannel channel, String externalIdentity) {
        try {
            customerIdentityService.findIdentity(organizationId, channel, externalIdentity)
                    .map(CustomerChannelIdentity::getCustomerId)
                    .ifPresent(customerId -> cancelPendingExecutions(organizationId, customerId));
        } catch (RuntimeException ex) {
            log.warn("Failed to process customer reply for journey cancellation organizationId={} channel={}", organizationId, channel, ex);
        }
    }

    private void cancelPendingExecutions(UUID organizationId, UUID customerId) {
        for (JourneyExecutionStatus status : CANCELABLE_STATUSES) {
            for (JourneyExecution execution : executionRepository.findByCustomerIdAndStatus(customerId, status)) {
                if (!execution.getOrganizationId().equals(organizationId)) {
                    continue;
                }
                transactionTemplate.executeWithoutResult(txStatus -> executionRepository.findById(execution.getId()).ifPresent(exec -> {
                    if (exec.getStatus() != JourneyExecutionStatus.PENDING) {
                        return;
                    }
                    exec.setStatus(JourneyExecutionStatus.COMPLETED);
                    exec.setEndedReason("CUSTOMER_RESPONDED");
                    exec.setNextRunAt(null);
                    exec.setLastCustomerReplyAt(LocalDateTime.now());
                    executionRepository.save(exec);
                }));
            }
        }
    }
}
