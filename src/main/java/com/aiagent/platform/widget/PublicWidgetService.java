package com.aiagent.platform.widget;

import com.aiagent.platform.conversation.ChatService;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.widget.dto.PublicWidgetConfigResponse;
import com.aiagent.platform.widget.dto.WidgetChatRequest;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public, unauthenticated widget runtime -- the only backend surface an anonymous website
 * visitor's browser ever talks to. Deliberately thin: {@link #chat} resolves the widget then
 * delegates straight to the existing {@link ChatService#sendMessage}, the same method {@code
 * ChatController} (the direct {@code /api/public/agents/{agentId}/chat} endpoint) already uses
 * -- there is no second LLM execution pipeline, no duplicated quota/usage logic, and {@link
 * com.aiagent.platform.llm.LlmUsageGuard} is reached exactly the same way either path is used.
 *
 * <p>Every method starts by resolving an ENABLED widget (see {@link #requireEnabledWidget}) --
 * a nonexistent public id and a disabled widget are deliberately indistinguishable (see {@link
 * WidgetNotFoundException}). Neither method ever returns or logs {@code agentId} or {@code
 * organizationId} to the caller.
 */
@Service
public class PublicWidgetService {

    private final WidgetConfigRepository widgetConfigRepository;
    private final ChatService chatService;

    public PublicWidgetService(WidgetConfigRepository widgetConfigRepository, ChatService chatService) {
        this.widgetConfigRepository = widgetConfigRepository;
        this.chatService = chatService;
    }

    @Transactional(readOnly = true)
    public PublicWidgetConfigResponse getConfig(UUID publicId, String originHeader) {
        WidgetConfig widget = requireEnabledWidget(publicId);
        enforceOriginRestriction(widget, originHeader);

        return new PublicWidgetConfigResponse(
                widget.getPublicId(),
                widget.getTitle(),
                widget.getWelcomeMessage(),
                widget.getLauncherPosition(),
                widget.getThemeColor(),
                widget.getPlaceholderText(),
                widget.getAvatarUrl());
    }

    /**
     * Widget-enabled/origin checks happen here, BEFORE {@link ChatService#sendMessage} is ever
     * called -- {@code ChatService} itself still independently verifies the agent exists and is
     * ACTIVE (it has no notion of "widget" at all), so both layers' checks apply; neither one
     * bypasses the other. Quota/rate-limit protection is unaffected by this method entirely --
     * it lives in {@link com.aiagent.platform.llm.LlmUsageGuard}, reached only via {@code
     * ChatService}, and in {@code RateLimitFilter}, which runs before this method is ever
     * invoked (see that filter's widget-chat rule).
     */
    public ChatResponse chat(UUID publicId, String originHeader, WidgetChatRequest request) {
        WidgetConfig widget = requireEnabledWidget(publicId);
        enforceOriginRestriction(widget, originHeader);

        ChatService.ChatResult result =
                chatService.sendMessage(widget.getAgentId(), request.conversationId(), request.message());
        ConversationMessage assistantMessage = result.assistantMessage();
        ChatMessageResponse messageResponse = new ChatMessageResponse(
                assistantMessage.getId(),
                assistantMessage.getRole().name(),
                assistantMessage.getContent(),
                assistantMessage.getCreatedAt());
        return new ChatResponse(result.conversationId(), messageResponse);
    }

    /**
     * Deliberately NOT {@code @Transactional}: a single repository read already runs in its own
     * implicit transaction, and this is called from both {@link #getConfig} (already {@code
     * @Transactional}) and {@link #chat} (deliberately not, matching {@code ChatService}'s own
     * short-transactions-only pattern) -- annotating it here would silently not apply anyway
     * when called via {@code this.} from {@link #chat} (Spring AOP self-invocation).
     */
    private WidgetConfig requireEnabledWidget(UUID publicId) {
        WidgetConfig widget = widgetConfigRepository.findByPublicId(publicId).orElseThrow(WidgetNotFoundException::new);
        if (!widget.isEnabled()) {
            throw new WidgetNotFoundException();
        }
        return widget;
    }

    /**
     * No-op when the widget has no {@code allowedOrigins} configured (the default) -- domain
     * restriction is opt-in. When configured, a request with no {@code Origin} header at all is
     * treated as disallowed (fail closed): every real browser request from an embedded widget
     * script sends this header, so its absence means either a non-browser client or a browser
     * request that isn't actually cross-origin in the way this feature assumes.
     */
    private void enforceOriginRestriction(WidgetConfig widget, String originHeader) {
        String configured = widget.getAllowedOrigins();
        if (configured == null || configured.isBlank()) {
            return;
        }

        Set<String> allowed = Arrays.stream(configured.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .collect(Collectors.toSet());

        if (originHeader == null || !allowed.contains(originHeader.trim())) {
            throw new WidgetOriginNotAllowedException();
        }
    }
}
