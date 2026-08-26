package com.aiagent.platform.whatsapp;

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
 * Owns the full inbound webhook lifecycle: Meta's one-time subscription verification handshake
 * (see {@link #verifySubscription}), and every actual event delivery (see {@link
 * #handleWebhookEvent}) -- signature verification, normalization into {@link
 * InboundWhatsAppMessage}, idempotency, routing, and dispatch into {@link WhatsAppChatService}.
 * {@link WhatsAppWebhookController} itself contains no business logic at all, per the phase's own
 * explicit "do not put business logic directly into webhook/controller code" requirement.
 *
 * <p><strong>Processing model (synchronous, deliberately no Kafka/RabbitMQ):</strong> this
 * processes each inbound text message fully within the webhook POST request, exactly mirroring
 * how every other chat entry point in this codebase already works ({@code ChatController}, {@code
 * PublicWidgetService#chat}) -- there is no precedent anywhere in this application for
 * asynchronous chat processing, and introducing one here would meaningfully complicate
 * idempotency (a retry arriving mid-processing must never risk a double-send) for no benefit: an
 * ordinary LLM turn (a few seconds, occasionally longer with tool calls) comfortably fits within
 * Meta's webhook response timeout/retry budget. The idempotency INSERT happens first, in its own
 * short transaction, exactly like {@code ChatService}'s own prepare/persist split -- a
 * concurrent or retried delivery for the same {@code providerMessageId} loses the {@code INSERT
 * ... ON CONFLICT} race immediately and is skipped before any slow work starts; it never needs to
 * wait for or interrupt the delivery that is already processing.
 */
@Service
public class WhatsAppWebhookService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final String UNSUPPORTED_TYPE_REPLY =
            "Sorry, I can only read text messages right now. Please send your question as text.";

    private final String verifyToken;
    private final String appSecret;
    private final WhatsAppInboundEventRepository inboundEventRepository;
    private final ChannelAgentRouter channelAgentRouter;
    private final WhatsAppChatService whatsAppChatService;
    private final WhatsAppProvider whatsAppProvider;
    private final JourneyResponseListener journeyResponseListener;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public WhatsAppWebhookService(
            @Value("${META_WHATSAPP_VERIFY_TOKEN:}") String verifyToken,
            @Value("${META_WHATSAPP_APP_SECRET:}") String appSecret,
            WhatsAppInboundEventRepository inboundEventRepository,
            ChannelAgentRouter channelAgentRouter,
            WhatsAppChatService whatsAppChatService,
            WhatsAppProvider whatsAppProvider,
            JourneyResponseListener journeyResponseListener,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.verifyToken = verifyToken;
        this.appSecret = appSecret;
        this.inboundEventRepository = inboundEventRepository;
        this.channelAgentRouter = channelAgentRouter;
        this.whatsAppChatService = whatsAppChatService;
        this.whatsAppProvider = whatsAppProvider;
        this.journeyResponseListener = journeyResponseListener;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Meta's one-time subscription handshake: returns the challenge only when {@code mode} is
     * {@code "subscribe"} and {@code token} matches the configured {@code
     * META_WHATSAPP_VERIFY_TOKEN} exactly -- empty otherwise (including when the token is not
     * configured at all, a safe-closed default). Never logs the token itself, configured or
     * received, per the phase's explicit "never log verification secrets" requirement.
     */
    public Optional<String> verifySubscription(String mode, String token, String challenge) {
        if (verifyToken == null || verifyToken.isBlank()) {
            log.warn("WhatsApp webhook verification attempted but META_WHATSAPP_VERIFY_TOKEN is not configured");
            return Optional.empty();
        }
        if (!"subscribe".equals(mode) || token == null || !constantTimeEquals(token, verifyToken)) {
            log.warn("WhatsApp webhook verification failed mode={}", mode);
            return Optional.empty();
        }
        return Optional.ofNullable(challenge);
    }

    /** Verifies the signature, then processes every text message found in the payload; never throws past signature verification -- every per-message failure is caught and logged so one malformed/unroutable message never breaks the rest of the batch or the webhook response. */
    public void handleWebhookEvent(String rawBody, String signatureHeader) {
        verifySignature(rawBody, signatureHeader);

        List<InboundWhatsAppMessage> messages;
        try {
            messages = parseMessages(rawBody);
        } catch (RuntimeException ex) {
            log.warn("Failed to parse WhatsApp webhook payload", ex);
            return;
        }

        for (InboundWhatsAppMessage message : messages) {
            try {
                processMessage(message);
            } catch (RuntimeException ex) {
                log.error("Failed to process WhatsApp webhook message providerMessageId={}", message.providerMessageId(), ex);
            }
        }
    }

    private void processMessage(InboundWhatsAppMessage message) {
        if (!firstDelivery(message)) {
            log.info("Duplicate WhatsApp webhook delivery skipped providerMessageId={}", message.providerMessageId());
            return;
        }

        Optional<ChannelRoutingResult> routing = channelAgentRouter.resolve(message.phoneNumberId());
        if (routing.isEmpty()) {
            log.warn("Could not route WhatsApp message: no usable connection phoneNumberId={}", message.phoneNumberId());
            return;
        }
        ChannelRoutingResult resolved = routing.get();
        journeyResponseListener.onCustomerReplied(resolved.organizationId(), ConversationChannel.WHATSAPP, message.fromPhone());

        if (!message.isText()) {
            log.info("Unsupported WhatsApp message type={} organizationId={}", message.messageType(), resolved.organizationId());
            whatsAppProvider.sendTextMessage(resolved.connection(), message.fromPhone(), UNSUPPORTED_TYPE_REPLY);
            return;
        }

        whatsAppChatService.handleInboundMessage(resolved.organizationId(), resolved.agentId(), message.fromPhone(), message.text());
    }

    /**
     * A short, explicit {@link TransactionTemplate} transaction -- NOT {@code @Transactional} --
     * because this is called from {@link #processMessage}/{@link #handleWebhookEvent} within the
     * SAME class (self-invocation via {@code this.}), which Spring AOP proxies never intercept;
     * an {@code @Transactional} annotation here would be silently ignored, leaving the {@code
     * @Modifying} native query below with no active transaction at all (found via this exact
     * failure during testing). Mirrors {@code ApprovalService}/{@code ChatService}'s identical,
     * already-established self-invocation-safe pattern.
     */
    boolean firstDelivery(InboundWhatsAppMessage message) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status ->
                inboundEventRepository.insertIfAbsent(message.providerMessageId(), null, message.phoneNumberId()) > 0));
    }

    /** Normalizes Meta's {@code entry[].changes[].value.messages[]} shape into {@link InboundWhatsAppMessage} -- see that record's Javadoc for why nothing past this method ever sees Meta's own JSON structure. Non-message changes (status updates, etc.) are silently skipped, never treated as an error. */
    List<InboundWhatsAppMessage> parseMessages(String rawBody) {
        List<InboundWhatsAppMessage> result = new ArrayList<>();
        JsonNode root = objectMapper.readTree(rawBody);
        JsonNode entries = root.path("entry");
        if (!entries.isArray()) {
            return result;
        }
        for (JsonNode entry : entries) {
            JsonNode changes = entry.path("changes");
            if (!changes.isArray()) {
                continue;
            }
            for (JsonNode change : changes) {
                JsonNode value = change.path("value");
                String phoneNumberId = textOrNull(value.path("metadata"), "phone_number_id");
                JsonNode messages = value.path("messages");
                if (phoneNumberId == null || !messages.isArray()) {
                    continue;
                }
                for (JsonNode messageNode : messages) {
                    result.add(toInboundMessage(messageNode, phoneNumberId));
                }
            }
        }
        return result;
    }

    private InboundWhatsAppMessage toInboundMessage(JsonNode messageNode, String phoneNumberId) {
        String providerMessageId = textOrNull(messageNode, "id");
        String fromPhone = textOrNull(messageNode, "from");
        String type = textOrNull(messageNode, "type");
        String text = "text".equals(type) ? textOrNull(messageNode.path("text"), "body") : null;
        return new InboundWhatsAppMessage(providerMessageId, phoneNumberId, fromPhone, type, text);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private void verifySignature(String rawBody, String signatureHeader) {
        if (appSecret == null || appSecret.isBlank()) {
            log.warn("WhatsApp webhook received but META_WHATSAPP_APP_SECRET is not configured");
            throw new InvalidWhatsAppWebhookSignatureException("WhatsApp webhook signature could not be verified");
        }
        if (signatureHeader == null || !signatureHeader.startsWith(SIGNATURE_PREFIX)) {
            throw new InvalidWhatsAppWebhookSignatureException("Missing or malformed WhatsApp webhook signature");
        }
        String expectedHex = signatureHeader.substring(SIGNATURE_PREFIX.length());
        String computedHex = computeHmacHex(rawBody, appSecret);
        if (!constantTimeEquals(expectedHex, computedHex)) {
            throw new InvalidWhatsAppWebhookSignatureException("WhatsApp webhook signature verification failed");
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
            throw new InvalidWhatsAppWebhookSignatureException("WhatsApp webhook signature could not be verified");
        }
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
