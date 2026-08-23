package com.aiagent.platform.widget;

import com.aiagent.platform.conversation.dto.ChatResponse;
import com.aiagent.platform.widget.dto.PublicWidgetConfigResponse;
import com.aiagent.platform.widget.dto.WidgetChatRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, unauthenticated endpoints for the embeddable widget runtime -- see {@code
 * SecurityConfig}, which permits exactly these two path/method pairs (and no generic {@code
 * /api/public/widgets/**} allow-list) under a separately-scoped, deliberately permissive CORS
 * policy (any origin, no credentials) distinct from the dashboard's own {@code
 * app.cors.allowed-origins} policy -- an embeddable widget must be callable from arbitrary
 * third-party websites, which the dashboard's origin allowlist is not meant to cover.
 * {@code publicId} identifies the widget (see {@link WidgetConfig#getPublicId()}), never the
 * agent's own database id.
 */
@RestController
@RequestMapping("/api/public/widgets/{publicId}")
public class PublicWidgetController {

    private final PublicWidgetService publicWidgetService;

    public PublicWidgetController(PublicWidgetService publicWidgetService) {
        this.publicWidgetService = publicWidgetService;
    }

    @GetMapping("/config")
    public ResponseEntity<PublicWidgetConfigResponse> getConfig(
            @PathVariable UUID publicId, HttpServletRequest request) {
        return ResponseEntity.ok(publicWidgetService.getConfig(publicId, request.getHeader(HttpHeaders.ORIGIN)));
    }

    @PostMapping("/chat")
    public ResponseEntity<ChatResponse> chat(
            @PathVariable UUID publicId, @Valid @RequestBody WidgetChatRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(
                publicWidgetService.chat(publicId, httpRequest.getHeader(HttpHeaders.ORIGIN), request));
    }
}
