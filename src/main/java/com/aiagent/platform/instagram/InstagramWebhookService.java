package com.aiagent.platform.instagram;

import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.journey.JourneyResponseListener;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Owns the full inbound Instagram webhook lifecycle -- Meta's one-time subscription verification
 * handshake (see {@link #verifySubscription}), and every actual event delivery (see {@link
 * #handleWebhookEvent}): signature verification, normalization into {@link
 * InboundInstagramMessage}, idempotency, routing, and dispatch into {@link InstagramChatService}.
 * {@link InstagramWebhookController} itself contains no business logic at all -- mirrors {@code
 * WhatsAppWebhookService} exactly, including its synchronous (no queue/broker) processing model
 * and its "idempotency INSERT happens first, in its own short transaction" ordering.
 *
 * <p><strong>Payload shape:</strong> Instagram Messaging webhooks use the shared Meta Messenger-
 * style {@code entry[].messaging[]} shape (distinct from WhatsApp Cloud API's own {@code
 * entry[].changes[].value.messages[]} shape) -- see {@link #parseMessages}. The signature
 * verification mechanism ({@code X-Hub-Signature-256}, HMAC-SHA256 over the raw body) is
 * identical to WhatsApp's, since both run on the same underlying Meta webhooks infrastructure.
 *
 * <p><strong>Echo suppression (do not remove):</strong> Meta echoes the business's OWN outbound
 * messages back through this same webhook (an {@code is_echo: true} message object) -- {@link
 * #parseMessages} discards these before they ever reach {@link InstagramChatService}. Without
 * this, the platform's own reply would be re-ingested as if the customer had sent it, producing
 * exactly the "accidental message loop" this phase's spec explicitly warns against.
 */
@Service
public class InstagramWebhookService {

    private static final Logger log = LoggerFactory.getLogger(InstagramWebhookService.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final String UNSUPPORTED_TYPE_REPLY =
            "Sorry, I can only read text messages right now. Please send your question as text.";

    private final String verifyToken;
    private final String appSecret;
    private final InstagramInboundEventRepository inboundEventRepository;
    private final InstagramChannelAgentRouter channelAgentRouter;
    private final InstagramChatService instagramChatService;
    private final InstagramProvider instagramProvider;
    private final JourneyResponseListener journeyResponseListener;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public InstagramWebhookService(
            @Value("${META_INSTAGRAM_VERIFY_TOKEN:}") String verifyToken,
            @Value("${META_INSTAGRAM_APP_SECRET:}") String appSecret,
            InstagramInboundEventRepository inboundEventRepository,
            InstagramChannelAgentRouter channelAgentRouter,
            InstagramChatService instagramChatService,
            InstagramProvider instagramProvider,
            JourneyResponseListener journeyResponseListener,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.verifyToken = verifyToken;
        this.appSecret = appSecret;
        this.inboundEventRepository = inboundEventRepository;
        this.channelAgentRouter = channelAgentRouter;
        this.instagramChatService = instagramChatService;
        this.instagramProvider = instagramProvider;
        this.journeyResponseListener = journeyResponseListener;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Meta's one-time subscription handshake -- mirrors {@code WhatsAppWebhookService#verifySubscription} exactly, including its safe-closed default when unconfigured and its never-log-the-token rule. */
    public Optional<String> verifySubscription(String mode, String token, String challenge) {
        if (verifyToken == null || verifyToken.isBlank()) {
            log.warn("Instagram webhook verification attempted but META_INSTAGRAM_VERIFY_TOKEN is not configured");
            return Optional.empty();
        }
        if (!"subscribe".equals(mode) || token == null || !constantTimeEquals(token, verifyToken)) {
            log.warn("Instagram webhook verification failed mode={}", mode);
            return Optional.empty();
        }
        return Optional.ofNullable(challenge);
    }

    /** Verifies the signature, then processes every text message found in the payload; never throws past signature verification -- every per-message failure is caught and logged so one malformed/unroutable message never breaks the rest of the batch or the webhook response. */
    public void handleWebhookEvent(String rawBody, String signatureHeader) {
        verifySignature(rawBody, signatureHeader);

        List<InboundInstagramMessage> messages;
        try {
            messages = parseMessages(rawBody);
        } catch (RuntimeException ex) {
            log.warn("Failed to parse Instagram webhook payload", ex);
            return;
        }

        for (InboundInstagramMessage message : messages) {
            try {
                processMessage(message);
            } catch (RuntimeException ex) {
                log.error("Failed to process Instagram webhook message providerMessageId={}", message.providerMessageId(), ex);
            }
        }
    }

    private void processMessage(InboundInstagramMessage message) {
        if (!firstDelivery(message)) {
            log.info("Duplicate Instagram webhook delivery skipped providerMessageId={}", message.providerMessageId());
            return;
        }

        Optional<InstagramChannelRoutingResult> routing = channelAgentRouter.resolve(message.instagramBusinessAccountId());
        if (routing.isEmpty()) {
            log.warn(
                    "Could not route Instagram message: no usable connection instagramBusinessAccountId={}",
                    message.instagramBusinessAccountId());
            return;
        }
        InstagramChannelRoutingResult resolved = routing.get();
        journeyResponseListener.onCustomerReplied(resolved.organizationId(), ConversationChannel.INSTAGRAM, message.externalUserId());

        if (!message.isText()) {
            log.info("Unsupported Instagram message type={} organizationId={}", message.messageType(), resolved.organizationId());
            instagramProvider.sendTextMessage(resolved.connection(), message.externalUserId(), UNSUPPORTED_TYPE_REPLY);
            return;
        }

        instagramChatService.handleInboundMessage(resolved.organizationId(), resolved.agentId(), message.externalUserId(), message.text());
    }

    /** A short, explicit {@link TransactionTemplate} transaction -- NOT {@code @Transactional} -- see {@code WhatsAppWebhookService#firstDelivery}'s identical Javadoc for why (self-invocation via {@code this.} within the same class bypasses Spring AOP proxies). */
    boolean firstDelivery(InboundInstagramMessage message) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status ->
                inboundEventRepository.insertIfAbsent(message.providerMessageId(), null, message.instagramBusinessAccountId()) > 0));
    }

    /**
     * Normalizes Meta's {@code entry[].messaging[]} shape into {@link InboundInstagramMessage} --
     * see that record's Javadoc for why nothing past this method ever sees Meta's own JSON
     * structure. Echoes ({@code message.is_echo == true}) and non-message events (postbacks,
     * reactions, read receipts) are silently skipped, never treated as an error.
     */
    List<InboundInstagramMessage> parseMessages(String rawBody) {
        List<InboundInstagramMessage> result = new ArrayList<>();
        JsonNode root = objectMapper.readTree(rawBody);
        JsonNode entries = root.path("entry");
        if (!entries.isArray()) {
            return result;
        }
        for (JsonNode entry : entries) {
            String entryId = textOrNull(entry, "id");
            JsonNode messaging = entry.path("messaging");
            if (!messaging.isArray()) {
                continue;
            }
            for (JsonNode messagingEvent : messaging) {
                JsonNode messageNode = messagingEvent.path("message");
                if (messageNode.isMissingNode() || messageNode.isNull()) {
                    continue;
                }
                if (messageNode.path("is_echo").asBoolean(false)) {
                    continue;
                }
                String senderId = textOrNull(messagingEvent.path("sender"), "id");
                String recipientId = textOrNull(messagingEvent.path("recipient"), "id");
                String instagramBusinessAccountId = recipientId != null ? recipientId : entryId;
                if (senderId == null || instagramBusinessAccountId == null) {
                    continue;
                }
                result.add(toInboundMessage(messageNode, instagramBusinessAccountId, senderId));
            }
        }
        return result;
    }

    private InboundInstagramMessage toInboundMessage(JsonNode messageNode, String instagramBusinessAccountId, String senderId) {
        String providerMessageId = textOrNull(messageNode, "mid");
        String text = textOrNull(messageNode, "text");
        String type = text != null ? "text" : "unsupported";
        return new InboundInstagramMessage(providerMessageId, instagramBusinessAccountId, senderId, type, text);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private void verifySignature(String rawBody, String signatureHeader) {
        if (appSecret == null || appSecret.isBlank()) {
            log.warn("Instagram webhook received but META_INSTAGRAM_APP_SECRET is not configured");
            throw new InvalidInstagramWebhookSignatureException("Instagram webhook signature could not be verified");
        }
        if (signatureHeader == null || !signatureHeader.startsWith(SIGNATURE_PREFIX)) {
            throw new InvalidInstagramWebhookSignatureException("Missing or malformed Instagram webhook signature");
        }
        String expectedHex = signatureHeader.substring(SIGNATURE_PREFIX.length());
        String computedHex = computeHmacHex(rawBody, appSecret);
        if (!constantTimeEquals(expectedHex, computedHex)) {
            throw new InvalidInstagramWebhookSignatureException("Instagram webhook signature verification failed");
        }
    }

    private String computeHmacHex(String rawBody, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM));
            byte[] digest = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new InvalidInstagramWebhookSignatureException("Instagram webhook signature could not be verified");
        }
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
