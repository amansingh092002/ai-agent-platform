package com.aiagent.platform.analytics;

import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The ONLY place {@link OutcomeEvent} rows are written -- called from the handful of existing
 * services that already own a genuine, trusted domain transition ({@code LeadService}, {@code
 * AppointmentService}, {@code TransferToHumanTool}, {@code VoiceSessionService}, {@code
 * CrmSyncService}, {@code SendEmailTool}). This class changes no business behavior on its own;
 * it only observes what those classes already did and durably committed.
 *
 * <p><strong>Never breaks the core business action (hard requirement, section 35):</strong> some
 * callers (e.g. {@code VoiceSessionService#finalize}, {@code ApprovalService}) invoke {@link
 * #record} from WITHIN their own already-open transaction. Unlike {@code TraceRecorder} (which is
 * only ever called AFTER its caller's own transaction has already closed), this class cannot make
 * that assumption -- so every write here runs in a genuinely SEPARATE physical transaction
 * ({@link TransactionDefinition#PROPAGATION_REQUIRES_NEW}), wrapped in its own try/catch. A
 * failure recording an outcome event can therefore never poison, roll back, or otherwise affect
 * the caller's own already-in-progress transaction -- it is only ever logged at WARN and
 * swallowed. Outcome analytics is observability, never the transactional source of truth.
 *
 * <p><strong>Idempotency:</strong> {@link OutcomeEventRepository#insertIfAbsent} is a real
 * Postgres {@code INSERT ... ON CONFLICT DO NOTHING} keyed on {@code (organizationId,
 * outcomeType, sourceType, sourceId)} -- a retried request or a duplicate webhook delivery
 * observing the same trusted transition again is a silent no-op, never a duplicate row (section
 * 34).
 *
 * <p><strong>Channel resolution:</strong> if a caller does not already know the channel (most
 * don't -- {@code Lead}/{@code Appointment} carry a {@code conversationId} but not a channel
 * directly), this class resolves it with one indexed lookup by {@code conversationId}. If the
 * conversation cannot be found, the channel is left {@code null} ("unknown," never guessed -- see
 * section 13).
 */
@Component
public class OutcomeEventService {

    private static final Logger log = LoggerFactory.getLogger(OutcomeEventService.class);

    private final OutcomeEventRepository repository;
    private final ConversationRepository conversationRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public OutcomeEventService(
            OutcomeEventRepository repository, ConversationRepository conversationRepository, ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.conversationRepository = conversationRepository;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Channel resolved automatically from {@code conversationId} (may be {@code null} if unknown). */
    public void record(
            UUID organizationId, UUID agentId, UUID conversationId, OutcomeType outcomeType, OutcomeStatus outcomeStatus,
            OutcomeSourceType sourceType, UUID sourceId, Object metadata) {
        record(organizationId, agentId, conversationId, resolveChannel(conversationId), outcomeType, outcomeStatus, sourceType, sourceId, metadata);
    }

    /** For a caller that already knows the channel with certainty (e.g. {@code VoiceSessionService}, which is voice by definition) -- avoids a redundant lookup. */
    public void record(
            UUID organizationId, UUID agentId, UUID conversationId, ConversationChannel channel, OutcomeType outcomeType,
            OutcomeStatus outcomeStatus, OutcomeSourceType sourceType, UUID sourceId, Object metadata) {
        try {
            String metadataJson = metadata != null ? objectMapper.writeValueAsString(metadata) : null;
            transactionTemplate.executeWithoutResult(status -> repository.insertIfAbsent(
                    organizationId, agentId, conversationId, channel != null ? channel.name() : null, outcomeType.name(),
                    outcomeStatus.name(), sourceType.name(), sourceId, Instant.now(), metadataJson));
        } catch (RuntimeException ex) {
            log.warn(
                    "Failed to record outcome event -- the underlying business action already succeeded and is unaffected. "
                            + "organizationId={} outcomeType={} sourceType={} sourceId={}",
                    organizationId, outcomeType, sourceType, sourceId, ex);
        }
    }

    private ConversationChannel resolveChannel(UUID conversationId) {
        if (conversationId == null) {
            return null;
        }
        return conversationRepository.findById(conversationId).map(Conversation::getChannel).orElse(null);
    }
}
